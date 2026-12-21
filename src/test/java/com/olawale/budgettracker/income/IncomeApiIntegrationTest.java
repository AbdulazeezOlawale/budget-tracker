package com.olawale.budgettracker.income;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
import com.olawale.budgettracker.entity.Category;
import com.olawale.budgettracker.entity.Income;
import com.olawale.budgettracker.entity.RefreshToken;
import com.olawale.budgettracker.entity.User;
import com.olawale.budgettracker.repository.CategoryRepository;
import com.olawale.budgettracker.repository.IncomeRepository;
import com.olawale.budgettracker.repository.RefreshTokenRepository;
import com.olawale.budgettracker.repository.UserRepository;
import com.olawale.budgettracker.service.JwtService;

/**
 * Integration tests against the project's real configured PostgreSQL. Verifies
 * the income layer with categories: security chain, JSON contract, Flyway
 * schema, owner enforcement, and the database's independent enforcement of the
 * amount floor.
 */
@SpringBootTest
@AutoConfigureMockMvc
class IncomeApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private IncomeRepository incomeRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Value("${app.jwt.secret}")
    private String jwtSecret;

    private final List<Long> incomeIdsToClean = new java.util.ArrayList<>();
    private final List<Long> categoryIdsToClean = new java.util.ArrayList<>();
    private final List<Long> userIdsToClean = new java.util.ArrayList<>();

    @AfterEach
    void cleanData() {
        // Delete in FK order: incomes -> categories -> refresh_tokens -> users
        incomeRepository.deleteAll();
        categoryRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        userRepository.deleteAll();
        incomeIdsToClean.clear();
        categoryIdsToClean.clear();
        userIdsToClean.clear();
    }

    private User createUser(String email) {
        User user = userRepository.save(User.builder()
                .fullName("Income Tester").email(email)
                .passwordHash(passwordEncoder.encode("supersecretpw1")).build());
        userIdsToClean.add(user.getId());
        return user;
    }

    private Category createCategory(User owner, String name, String type) {
        Category category = categoryRepository.save(Category.builder()
                .user(owner).name(name).type(type).build());
        categoryIdsToClean.add(category.getId());
        return category;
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
    @DisplayName("Flyway migration created the incomes table with category_id FK and constraints")
    void migrationCreatedSchema() {
        Integer columns = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM information_schema.columns
                WHERE table_name = 'incomes'
                  AND column_name IN ('id','user_id','category_id','amount','created_at')
                """, Integer.class);
        assertThat(columns).isEqualTo(5);

        Integer check = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM information_schema.table_constraints
                WHERE table_name = 'incomes' AND constraint_name = 'chk_income_amount'
                """, Integer.class);
        assertThat(check).isEqualTo(1);

        Integer fk = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM information_schema.table_constraints
                WHERE table_name = 'incomes' AND constraint_name = 'fk_incomes_category'
                """, Integer.class);
        assertThat(fk).isEqualTo(1);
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
        assertThat(fieldNames).containsExactly("id", "amount", "categoryId", "categoryName", "createdAt");

        Income persisted = incomeRepository.findById(json.get("id").asLong()).orElseThrow();
        incomeIdsToClean.add(persisted.getId());
        assertThat(persisted.getAmount()).isEqualByComparingTo("50000.00");
        // Ownership came from the principal: the injected userId was ignored.
        assertThat(persisted.getUser().getId()).isEqualTo(owner.getId());
        assertThat(persisted.getCreatedAt()).isNotNull();
        assertThat(persisted.getCategory()).isNull();
    }

    @Test
    @DisplayName("income with category → categoryId and categoryName in response")
    void createsIncomeWithCategory() throws Exception {
        User owner = createUser("catowner" + System.nanoTime() + "@test.com");
        Category category = createCategory(owner, "Salary", "INCOME");

        String body = objectMapper.writeValueAsString(java.util.Map.of(
                "amount", new BigDecimal("5000.00"),
                "categoryId", category.getId()));

        MvcResult result = postIncome(bearer(owner), body);
        assertThat(result.getResponse().getStatus()).isEqualTo(201);

        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(json.get("categoryId").asLong()).isEqualTo(category.getId());
        assertThat(json.get("categoryName").asText()).isEqualTo("Salary");

        Income persisted = incomeRepository.findById(json.get("id").asLong()).orElseThrow();
        incomeIdsToClean.add(persisted.getId());
        assertThat(persisted.getCategory().getId()).isEqualTo(category.getId());
    }

    @Test
    @DisplayName("income with category belonging to another user → 404")
    void rejectsOtherUsersCategory() throws Exception {
        User owner = createUser("owner" + System.nanoTime() + "@test.com");
        User other = createUser("other" + System.nanoTime() + "@test.com");
        Category otherCategory = createCategory(other, "Their Category", "INCOME");

        String body = objectMapper.writeValueAsString(java.util.Map.of(
                "amount", new BigDecimal("100.00"),
                "categoryId", otherCategory.getId()));

        assertThat(postIncome(bearer(owner), body).getResponse().getStatus()).isEqualTo(404);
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

    @Test
    @DisplayName("update income → 200, amount and category changed")
    void updateIncome() throws Exception {
        User owner = createUser("update" + System.nanoTime() + "@test.com");
        Category category1 = createCategory(owner, "Salary", "INCOME");
        Category category2 = createCategory(owner, "Bonus", "INCOME");
        String token = bearer(owner);

        MvcResult create = postIncome(token, "{\"amount\":10.00,\"categoryId\":" + category1.getId() + "}");
        Long id = objectMapper.readTree(create.getResponse().getContentAsString()).get("id").asLong();
        incomeIdsToClean.add(id);

        MvcResult result = mockMvc.perform(put("/api/v1/incomes/" + id)
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":25.00,\"categoryId\":" + category2.getId() + "}"))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);

        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(json.get("amount").asDouble()).isEqualTo(25.0);
        assertThat(json.get("categoryId").asLong()).isEqualTo(category2.getId());
    }

    @Test
    @DisplayName("patch income → 200, only amount changed")
    void patchIncome() throws Exception {
        User owner = createUser("patch" + System.nanoTime() + "@test.com");
        Category category = createCategory(owner, "Salary", "INCOME");
        String token = bearer(owner);

        MvcResult create = postIncome(token, "{\"amount\":10.00,\"categoryId\":" + category.getId() + "}");
        Long id = objectMapper.readTree(create.getResponse().getContentAsString()).get("id").asLong();
        incomeIdsToClean.add(id);

        MvcResult result = mockMvc.perform(patch("/api/v1/incomes/" + id)
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":15.00}"))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);

        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(json.get("amount").asDouble()).isEqualTo(15.0);
        assertThat(json.get("categoryId").asLong()).isEqualTo(category.getId());
    }

    @Test
    @DisplayName("user cannot update another user's income → 404")
    void rejectsUpdateOtherUsersIncome() throws Exception {
        User owner = createUser("owner" + System.nanoTime() + "@test.com");
        User other = createUser("other" + System.nanoTime() + "@test.com");
        String token = bearer(owner);

        MvcResult create = postIncome(token, "{\"amount\":10.00}");
        Long id = objectMapper.readTree(create.getResponse().getContentAsString()).get("id").asLong();
        incomeIdsToClean.add(id);

        assertThat(mockMvc.perform(put("/api/v1/incomes/" + id)
                        .header(HttpHeaders.AUTHORIZATION, bearer(other))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":999.00}"))
                .andReturn().getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    @DisplayName("user cannot delete another user's income → 404")
    void rejectsDeleteOtherUsersIncome() throws Exception {
        User owner = createUser("owner" + System.nanoTime() + "@test.com");
        User other = createUser("other" + System.nanoTime() + "@test.com");
        String token = bearer(owner);

        MvcResult create = postIncome(token, "{\"amount\":10.00}");
        Long id = objectMapper.readTree(create.getResponse().getContentAsString()).get("id").asLong();
        incomeIdsToClean.add(id);

        assertThat(mockMvc.perform(delete("/api/v1/incomes/" + id)
                        .header(HttpHeaders.AUTHORIZATION, bearer(other)))
                .andReturn().getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    @DisplayName("delete income → 204")
    void deleteIncome() throws Exception {
        User owner = createUser("delete" + System.nanoTime() + "@test.com");
        String token = bearer(owner);

        MvcResult create = postIncome(token, "{\"amount\":10.00}");
        Long id = objectMapper.readTree(create.getResponse().getContentAsString()).get("id").asLong();

        assertThat(mockMvc.perform(delete("/api/v1/incomes/" + id)
                        .header(HttpHeaders.AUTHORIZATION, token))
                .andReturn().getResponse().getStatus()).isEqualTo(204);

        assertThat(incomeRepository.findById(id)).isEmpty();
    }
}
