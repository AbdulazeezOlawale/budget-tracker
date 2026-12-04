package com.olawale.budgettracker.income;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.olawale.budgettracker.entity.Income;
import com.olawale.budgettracker.entity.User;
import com.olawale.budgettracker.repository.IncomeRepository;
import com.olawale.budgettracker.repository.UserRepository;
import com.olawale.budgettracker.service.JwtService;

/**
 * Integration tests against the project's real configured PostgreSQL, the same
 * convention as BudgetTrackerApplicationTests. Verifies the layers that only
 * exist together at runtime: security chain, JSON contract, Flyway schema,
 * and the database's independent enforcement of the amount floor.
 */
@SpringBootTest
@AutoConfigureMockMvc
class IncomeApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    // Plain Jackson instance: parsing the API responses needs no Boot customization,
    // and Boot 4's test context does not expose the ObjectMapper bean here.
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private IncomeRepository incomeRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Value("${app.jwt.secret}")
    private String jwtSecret;

    private final List<Long> incomeIdsToClean = new java.util.ArrayList<>();
    private final List<Long> userIdsToClean = new java.util.ArrayList<>();

    @AfterEach
    void cleanData() {
        incomeRepository.deleteAllById(incomeIdsToClean);
        userRepository.deleteAllById(userIdsToClean);
        incomeIdsToClean.clear();
        userIdsToClean.clear();
    }

    private User createUser(String email) {
        User user = userRepository.save(User.builder()
                .fullName("Income Tester").email(email)
                .passwordHash(passwordEncoder.encode("supersecretpw1")).build());
        userIdsToClean.add(user.getId());
        return user;
    }

    private String bearer(User user) {
        return "Bearer " + jwtService.issueAccessToken(user);
    }

    private MvcResult postIncome(String token, String json) throws Exception {
        return mockMvc.perform(post("/api/v1/incomes")
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andReturn();
    }

    @Test
    @DisplayName("Flyway migration created the incomes table with the intended constraints")
    void migrationCreatedSchema() {
        Integer columns = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM information_schema.columns
                WHERE table_name = 'incomes'
                  AND column_name IN ('id','user_id','amount','created_at')
                """, Integer.class);
        assertThat(columns).isEqualTo(4);

        Integer check = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM information_schema.table_constraints
                WHERE table_name = 'incomes' AND constraint_name = 'chk_income_amount'
                """, Integer.class);
        assertThat(check).isEqualTo(1);
    }

    @Test
    @DisplayName("valid request → 201, only public fields, correct owner and amount persisted")
    void createsIncomeForAuthenticatedUser() throws Exception {
        User owner = createUser("owner" + System.nanoTime() + "@test.com");
        User other = createUser("other" + System.nanoTime() + "@test.com");

        // Attacker-style body: tries to inject ownership for another account.
        String body = objectMapper.writeValueAsString(java.util.Map.of(
                "amount", new BigDecimal("50000.00"),
                "userId", other.getId()));

        MvcResult result = postIncome(bearer(owner), body);
        assertThat(result.getResponse().getStatus()).isEqualTo(201);

        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        List<String> fieldNames = new java.util.ArrayList<>();
        json.fieldNames().forEachRemaining(fieldNames::add);
        assertThat(fieldNames).containsExactly("id", "amount", "createdAt");

        Income persisted = incomeRepository.findById(json.get("id").asLong()).orElseThrow();
        incomeIdsToClean.add(persisted.getId());
        assertThat(persisted.getAmount()).isEqualByComparingTo("50000.00");
        // Ownership came from the principal: the injected userId was ignored.
        assertThat(persisted.getUser().getId()).isEqualTo(owner.getId());
        assertThat(persisted.getCreatedAt()).isNotNull();
    }

    @Test
    @DisplayName("missing amount → 400")
    void missingAmountRejected() throws Exception {
        User owner = createUser("missing" + System.nanoTime() + "@test.com");
        assertThat(postIncome(bearer(owner), "{}").getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    @DisplayName("zero, negative and sub-1.00 amounts → 400")
    void nonPositiveAmountsRejected() throws Exception {
        User owner = createUser("floor" + System.nanoTime() + "@test.com");
        String token = bearer(owner);
        for (String invalid : new String[]{"0", "0.00", "-5", "-0.01", "0.99"}) {
            assertThat(postIncome(token, "{\"amount\":" + invalid + "}").getResponse().getStatus())
                    .as("amount %s must be rejected", invalid).isEqualTo(400);
        }
    }

    @Test
    @DisplayName("more than two decimal places → 400")
    void excessFractionRejected() throws Exception {
        User owner = createUser("scale" + System.nanoTime() + "@test.com");
        assertThat(postIncome(bearer(owner), "{\"amount\":10.999}").getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    @DisplayName("malformed JSON → 400, not 500")
    void malformedJsonRejected() throws Exception {
        User owner = createUser("malformed" + System.nanoTime() + "@test.com");
        assertThat(postIncome(bearer(owner), "{ not json").getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    @DisplayName("missing, forged and expired access tokens → 401 JSON")
    void authenticationEnforced() throws Exception {
        User owner = createUser("expired" + System.nanoTime() + "@test.com");
        String validJson = "{\"amount\":100.00}";

        // missing token
        assertThat(mockMvc.perform(post("/api/v1/incomes")
                        .contentType(MediaType.APPLICATION_JSON).content(validJson))
                .andReturn().getResponse().getStatus()).isEqualTo(401);

        // forged token (signature broken)
        assertThat(postIncome(bearer(owner) + "TAMPER", validJson).getResponse().getStatus()).isEqualTo(401);

        // expired token: same key, zero-minute access ttl → exp in the past
        JwtService zeroTtl = new JwtService(jwtSecret, 0, 10080);
        String expired = "Bearer " + zeroTtl.issueAccessToken(owner);
        assertThat(postIncome(expired, validJson).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("database rejects amount below 1.00 independently of Java validation")
    void databaseEnforcesAmountFloor() {
        User owner = createUser("dbcheck" + System.nanoTime() + "@test.com");
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO incomes (user_id, amount) VALUES (?, ?)",
                owner.getId(), new BigDecimal("0.00")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("database rejects a foreign key to a non-existent user")
    void databaseEnforcesForeignKey() {
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO incomes (user_id, amount) VALUES (?, ?)",
                987654321L, new BigDecimal("50.00")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("multiple independent inserts are preserved with distinct ids")
    void independentInsertsPreserved() throws Exception {
        User owner = createUser("multi" + System.nanoTime() + "@test.com");
        String token = bearer(owner);

        MvcResult first = postIncome(token, "{\"amount\":10.00}");
        MvcResult second = postIncome(token, "{\"amount\":20.00}");
        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        assertThat(second.getResponse().getStatus()).isEqualTo(201);

        JsonNode a = objectMapper.readTree(first.getResponse().getContentAsString());
        JsonNode b = objectMapper.readTree(second.getResponse().getContentAsString());
        assertThat(a.get("id").asLong()).isNotEqualTo(b.get("id").asLong());
        incomeIdsToClean.add(a.get("id").asLong());
        incomeIdsToClean.add(b.get("id").asLong());
        assertThat(incomeRepository.countByUser_Id(owner.getId())).isEqualTo(2);
    }
}
