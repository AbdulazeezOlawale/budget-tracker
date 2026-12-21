package com.olawale.budgettracker.expense;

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
import com.olawale.budgettracker.entity.Expense;
import com.olawale.budgettracker.entity.Income;
import com.olawale.budgettracker.entity.RefreshToken;
import com.olawale.budgettracker.entity.User;
import com.olawale.budgettracker.repository.CategoryRepository;
import com.olawale.budgettracker.repository.ExpenseRepository;
import com.olawale.budgettracker.repository.IncomeRepository;
import com.olawale.budgettracker.repository.RefreshTokenRepository;
import com.olawale.budgettracker.repository.UserRepository;
import com.olawale.budgettracker.service.JwtService;

/**
 * Integration tests against the project's real configured PostgreSQL. Verifies
 * the expense layer with categories: security chain, JSON contract, Flyway
 * schema, owner enforcement, and the database's independent enforcement of the
 * amount floor.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ExpenseApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ExpenseRepository expenseRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private IncomeRepository incomeRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Value("${app.jwt.secret}")
    private String jwtSecret;

    @AfterEach
    void cleanData() {
        // Delete in FK order: expenses -> categories -> incomes -> refresh_tokens -> users
        expenseRepository.deleteAll();
        categoryRepository.deleteAll();
        incomeRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        userRepository.deleteAll();
    }

    private User createUser(String email) {
        User user = userRepository.save(User.builder()
                .fullName("Expense Tester").email(email)
                .passwordHash(passwordEncoder.encode("supersecretpw1")).build());
        return user;
    }

    private Category createCategory(User owner, String name, String type) {
        return categoryRepository.save(Category.builder()
                .user(owner).name(name).type(type).build());
    }

    private String bearer(User user) {
        return "Bearer " + jwtService.issueAccessToken(user);
    }

    private MvcResult postExpense(String token, String json) throws Exception {
        return mockMvc.perform(post("/api/v1/expenses")
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andReturn();
    }

    @Test
    @DisplayName("Flyway migration created the expenses table with category_id FK and constraints")
    void migrationCreatedSchema() {
        Integer columns = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM information_schema.columns
                WHERE table_name = 'expenses'
                  AND column_name IN ('id','user_id','category_id','amount','created_at')
                """, Integer.class);
        assertThat(columns).isEqualTo(5);

        Integer check = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM information_schema.table_constraints
                WHERE table_name = 'expenses' AND constraint_name = 'chk_expense_amount'
                """, Integer.class);
        assertThat(check).isEqualTo(1);

        Integer fk = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM information_schema.table_constraints
                WHERE table_name = 'expenses' AND constraint_name = 'fk_expenses_category'
                """, Integer.class);
        assertThat(fk).isEqualTo(1);
    }

    @Test
    @DisplayName("valid request → 201, only public fields, correct owner, category and amount persisted")
    void createsExpenseForAuthenticatedUser() throws Exception {
        User owner = createUser("owner" + System.nanoTime() + "@test.com");
        User other = createUser("other" + System.nanoTime() + "@test.com");
        Category category = createCategory(owner, "Groceries", "EXPENSE");

        // Attacker-style body: tries to inject ownership for another account.
        String body = objectMapper.writeValueAsString(java.util.Map.of(
                "categoryId", category.getId(),
                "amount", new BigDecimal("5000.00"),
                "userId", other.getId()));

        MvcResult result = postExpense(bearer(owner), body);
        assertThat(result.getResponse().getStatus()).isEqualTo(201);

        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        List<String> fieldNames = new java.util.ArrayList<>();
        json.fieldNames().forEachRemaining(fieldNames::add);
        assertThat(fieldNames).containsExactly("id", "categoryId", "categoryName", "amount", "createdAt");

        Expense persisted = expenseRepository.findById(json.get("id").asLong()).orElseThrow();
        assertThat(persisted.getCategory().getId()).isEqualTo(category.getId());
        assertThat(persisted.getAmount()).isEqualByComparingTo("5000.00");
        // Ownership came from the principal: the injected userId was ignored.
        assertThat(persisted.getUser().getId()).isEqualTo(owner.getId());
        assertThat(persisted.getCreatedAt()).isNotNull();
    }

    @Test
    @DisplayName("expense with category belonging to another user → 404")
    void rejectsOtherUsersCategory() throws Exception {
        User owner = createUser("owner" + System.nanoTime() + "@test.com");
        User other = createUser("other" + System.nanoTime() + "@test.com");
        Category otherCategory = createCategory(other, "Their Category", "EXPENSE");

        String body = objectMapper.writeValueAsString(java.util.Map.of(
                "categoryId", otherCategory.getId(),
                "amount", new BigDecimal("100.00")));

        assertThat(postExpense(bearer(owner), body).getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    @DisplayName("missing categoryId or amount → 400")
    void missingFieldsRejected() throws Exception {
        User owner = createUser("missing" + System.nanoTime() + "@test.com");
        assertThat(postExpense(bearer(owner), "{}").getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    @DisplayName("zero, negative and sub-1.00 amounts → 400")
    void nonPositiveAmountsRejected() throws Exception {
        User owner = createUser("floor" + System.nanoTime() + "@test.com");
        Category category = createCategory(owner, "Food", "EXPENSE");
        String token = bearer(owner);
        for (String invalid : new String[]{"0", "0.00", "-5", "-0.01", "0.99"}) {
            assertThat(postExpense(token, "{\"categoryId\":" + category.getId() + ",\"amount\":" + invalid + "}")
                    .getResponse().getStatus())
                    .as("amount %s must be rejected", invalid).isEqualTo(400);
        }
    }

    @Test
    @DisplayName("more than two decimal places → 400")
    void excessFractionRejected() throws Exception {
        User owner = createUser("scale" + System.nanoTime() + "@test.com");
        Category category = createCategory(owner, "Food", "EXPENSE");
        assertThat(postExpense(bearer(owner),
                "{\"categoryId\":" + category.getId() + ",\"amount\":10.999}").getResponse().getStatus())
                .isEqualTo(400);
    }

    @Test
    @DisplayName("malformed JSON → 400, not 500")
    void malformedJsonRejected() throws Exception {
        User owner = createUser("malformed" + System.nanoTime() + "@test.com");
        assertThat(postExpense(bearer(owner), "{ not json").getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    @DisplayName("missing, forged and expired access tokens → 401 JSON")
    void authenticationEnforced() throws Exception {
        User owner = createUser("expired" + System.nanoTime() + "@test.com");
        Category category = createCategory(owner, "Food", "EXPENSE");
        String validJson = "{\"categoryId\":" + category.getId() + ",\"amount\":100.00}";

        // missing token
        assertThat(mockMvc.perform(post("/api/v1/expenses")
                        .contentType(MediaType.APPLICATION_JSON).content(validJson))
                .andReturn().getResponse().getStatus()).isEqualTo(401);

        // forged token (signature broken)
        assertThat(postExpense(bearer(owner) + "TAMPER", validJson).getResponse().getStatus()).isEqualTo(401);

        // expired token: same key, zero-minute access ttl → exp in the past
        JwtService zeroTtl = new JwtService(jwtSecret, 0, 10080);
        String expired = "Bearer " + zeroTtl.issueAccessToken(owner);
        assertThat(postExpense(expired, validJson).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("user cannot access another user's expenses → 404")
    void ownerEnforcement() throws Exception {
        User owner = createUser("owner" + System.nanoTime() + "@test.com");
        User other = createUser("other" + System.nanoTime() + "@test.com");
        Category category = createCategory(owner, "Groceries", "EXPENSE");

        MvcResult result = postExpense(bearer(owner),
                "{\"categoryId\":" + category.getId() + ",\"amount\":5000.00}");
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        Long expenseId = json.get("id").asLong();

        // Other user tries to get this expense → 404
        assertThat(mockMvc.perform(get("/api/v1/expenses/" + expenseId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(other)))
                .andReturn().getResponse().getStatus()).isEqualTo(404);

        // Other user tries to delete this expense → 404
        assertThat(mockMvc.perform(delete("/api/v1/expenses/" + expenseId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(other)))
                .andReturn().getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    @DisplayName("list expenses returns only the authenticated user's expenses")
    void listExpensesOwnerScoped() throws Exception {
        User owner = createUser("list" + System.nanoTime() + "@test.com");
        User other = createUser("other2" + System.nanoTime() + "@test.com");
        Category category = createCategory(owner, "Food", "EXPENSE");

        String ownerToken = bearer(owner);
        String otherToken = bearer(other);

        postExpense(ownerToken, "{\"categoryId\":" + category.getId() + ",\"amount\":10.00}");
        postExpense(ownerToken, "{\"categoryId\":" + category.getId() + ",\"amount\":20.00}");
        postExpense(otherToken, "{\"categoryId\":" + category.getId() + ",\"amount\":30.00}");

        MvcResult result = mockMvc.perform(get("/api/v1/expenses")
                        .header(HttpHeaders.AUTHORIZATION, ownerToken))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);

        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(json.get("content").isArray()).isTrue();
        assertThat(json.get("content").size()).isEqualTo(2);
    }

    @Test
    @DisplayName("database rejects amount below 1.00 independently of Java validation")
    void databaseEnforcesAmountFloor() {
        User owner = createUser("dbcheck" + System.nanoTime() + "@test.com");
        Category category = createCategory(owner, "Food", "EXPENSE");
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO expenses (user_id, category_id, amount) VALUES (?, ?, ?)",
                owner.getId(), category.getId(), new BigDecimal("0.00")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("database rejects a foreign key to a non-existent user")
    void databaseEnforcesForeignKey() {
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO expenses (user_id, category_id, amount) VALUES (?, ?, ?)",
                987654321L, 1L, new BigDecimal("50.00")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("multiple independent inserts are preserved with distinct ids")
    void independentInsertsPreserved() throws Exception {
        User owner = createUser("multi" + System.nanoTime() + "@test.com");
        Category category = createCategory(owner, "Food", "EXPENSE");
        String token = bearer(owner);

        MvcResult first = postExpense(token, "{\"categoryId\":" + category.getId() + ",\"amount\":10.00}");
        MvcResult second = postExpense(token, "{\"categoryId\":" + category.getId() + ",\"amount\":20.00}");
        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        assertThat(second.getResponse().getStatus()).isEqualTo(201);

        JsonNode a = objectMapper.readTree(first.getResponse().getContentAsString());
        JsonNode b = objectMapper.readTree(second.getResponse().getContentAsString());
        assertThat(a.get("id").asLong()).isNotEqualTo(b.get("id").asLong());
        assertThat(expenseRepository.countByUser_Id(owner.getId())).isEqualTo(2);
    }

    @Test
    @DisplayName("update expense → 200, amount and category changed")
    void updateExpense() throws Exception {
        User owner = createUser("update" + System.nanoTime() + "@test.com");
        Category category1 = createCategory(owner, "Food", "EXPENSE");
        Category category2 = createCategory(owner, "Transport", "EXPENSE");
        String token = bearer(owner);

        MvcResult create = postExpense(token,
                "{\"categoryId\":" + category1.getId() + ",\"amount\":10.00}");
        Long id = objectMapper.readTree(create.getResponse().getContentAsString()).get("id").asLong();

        MvcResult result = mockMvc.perform(put("/api/v1/expenses/" + id)
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoryId\":" + category2.getId() + ",\"amount\":25.00}"))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);

        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(json.get("amount").asDouble()).isEqualTo(25.0);
        assertThat(json.get("categoryId").asLong()).isEqualTo(category2.getId());
    }

    @Test
    @DisplayName("patch expense → 200, only amount changed")
    void patchExpense() throws Exception {
        User owner = createUser("patch" + System.nanoTime() + "@test.com");
        Category category = createCategory(owner, "Food", "EXPENSE");
        String token = bearer(owner);

        MvcResult create = postExpense(token,
                "{\"categoryId\":" + category.getId() + ",\"amount\":10.00}");
        Long id = objectMapper.readTree(create.getResponse().getContentAsString()).get("id").asLong();

        MvcResult result = mockMvc.perform(patch("/api/v1/expenses/" + id)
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
    @DisplayName("delete expense → 204")
    void deleteExpense() throws Exception {
        User owner = createUser("delete" + System.nanoTime() + "@test.com");
        Category category = createCategory(owner, "Temp", "EXPENSE");
        String token = bearer(owner);

        MvcResult create = postExpense(token,
                "{\"categoryId\":" + category.getId() + ",\"amount\":10.00}");
        Long id = objectMapper.readTree(create.getResponse().getContentAsString()).get("id").asLong();

        assertThat(mockMvc.perform(delete("/api/v1/expenses/" + id)
                        .header(HttpHeaders.AUTHORIZATION, token))
                .andReturn().getResponse().getStatus()).isEqualTo(204);

        assertThat(expenseRepository.findById(id)).isEmpty();
    }
}
