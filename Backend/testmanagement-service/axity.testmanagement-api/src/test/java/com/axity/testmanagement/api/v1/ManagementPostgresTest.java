package com.axity.testmanagement.api.v1;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.*;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import com.google.gson.*;
import liquibase.integration.spring.SpringLiquibase;
import com.axity.testmanagement.commons.management.Definition;
import com.axity.testmanagement.service.management.ManagementService;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Requires a newly created disposable PostgreSQL 18; never points at a shared database. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("req003")
@EnabledIfEnvironmentVariable(named = "REQ003_TEST_DB_URL", matches = "jdbc:postgresql://127\\.0\\.0\\.1:.*")
class ManagementPostgresTest {
  @Autowired MockMvc mvc;
  @Autowired DataSource dataSource;
  @Autowired SpringLiquibase liquibase;
  @Autowired ManagementService service;
  @org.springframework.boot.test.web.server.LocalServerPort int port;
  private JdbcTemplate jdbc;
  private String project;
  private String application;
  private String base;

  @DynamicPropertySource static void database(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", () -> System.getenv("REQ003_TEST_DB_URL"));
    registry.add("spring.datasource.username", () -> System.getenv("REQ003_TEST_DB_USER"));
    registry.add("spring.datasource.password", () -> System.getenv("REQ003_TEST_DB_PASSWORD"));
    registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
    registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.PostgreSQLDialect");
    registry.add("spring.liquibase.enabled", () -> "true");
    registry.add("spring.jpa.show-sql", () -> "false");
    registry.add("dozer.mapping-files", () -> "classpath:mappings/testmanagement-mappings.xml");
  }

  @BeforeEach void createParents() throws Exception {
    jdbc = new JdbcTemplate(dataSource);
    project = create("/api/v1/projects", named("P" + UUID.randomUUID()), 201).get("id").getAsString();
    application = create("/api/v1/projects/" + project + "/applications", named("APP"), 201).get("id").getAsString();
    base = "/api/v1/projects/" + project + "/applications/" + application;
  }

  @Test void allCrudPaginationAndRestrictiveLifecycle() throws Exception {
    var p = json(mvc.perform(get("/api/v1/projects/" + project)).andExpect(status().isOk()).andReturn());
    assertEquals(0, p.get("lockVersion").getAsLong());
    assertNotNull(java.time.Instant.parse(p.get("createdAt").getAsString()));
    mvc.perform(get("/api/v1/projects").param("size", "1")).andExpect(status().isOk())
        .andExpect(jsonPath("$.size").value(1)).andExpect(jsonPath("$.page").value(0)).andExpect(jsonPath("$.items.length()").value(1));
    mvc.perform(get("/api/v1/projects/" + project + "/applications")).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
    var appBody = named("APP2"); appBody.put("lockVersion", 0);
    mvc.perform(put(base).contentType(MediaType.APPLICATION_JSON).content(new Gson().toJson(appBody)))
        .andExpect(status().isOk()).andExpect(jsonPath("$.lockVersion").value(1)).andExpect(jsonPath("$.projectId").value(project));
    var env = create(base + "/environments", Map.of("code", "DEV", "name", "Development", "baseUrl", "http://127.0.0.1:9999"), 201);
    String envPath = base + "/environments/" + env.get("id").getAsString();
    mvc.perform(get(envPath)).andExpect(status().isOk()).andExpect(jsonPath("$.applicationId").value(application));
    mvc.perform(get(base + "/environments")).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
    mvc.perform(put(envPath).contentType(MediaType.APPLICATION_JSON).content(new Gson().toJson(Map.of("code", "QA", "name", "QA", "baseUrl", "https://example.invalid", "lockVersion", 0))))
        .andExpect(status().isOk()).andExpect(jsonPath("$.lockVersion").value(1));
    var testCase = create(base + "/cases", caseInput("ONE"), 201);
    String casePath = base + "/cases/" + testCase.get("id").getAsString();
    mvc.perform(get(casePath)).andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1)).andExpect(jsonPath("$.applicationId").value(application));
    var update = caseInput("ONE"); update.put("lockVersion", 0);
    mvc.perform(put(casePath).contentType(MediaType.APPLICATION_JSON).content(new Gson().toJson(update)))
        .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(2)).andExpect(jsonPath("$.lockVersion").value(1));
    mvc.perform(delete(base).param("lockVersion", "1")).andExpect(status().isConflict());
    mvc.perform(delete("/api/v1/projects/" + project).param("lockVersion", "0")).andExpect(status().isConflict());
    mvc.perform(delete(envPath).param("lockVersion", "1")).andExpect(status().isNoContent());
    mvc.perform(get(casePath)).andExpect(status().isOk()); // no environment FK
    mvc.perform(delete(casePath).param("lockVersion", "1")).andExpect(status().isNoContent());
    mvc.perform(delete(base).param("lockVersion", "1")).andExpect(status().isNoContent());
    var projectUpdate = named("P" + UUID.randomUUID()); projectUpdate.put("lockVersion", 0);
    mvc.perform(put("/api/v1/projects/" + project).contentType(MediaType.APPLICATION_JSON).content(new Gson().toJson(projectUpdate)))
        .andExpect(status().isOk()).andExpect(jsonPath("$.lockVersion").value(1));
    mvc.perform(delete("/api/v1/projects/" + project).param("lockVersion", "1")).andExpect(status().isNoContent());
    mvc.perform(get("/api/v1/projects/" + project)).andExpect(status().isNotFound());
  }

  @Test void syntaxValidationUniquenessAndVersionErrorsAreSafe() throws Exception {
    mvc.perform(get("/api/v1/projects/not-a-uuid")).andExpect(status().isBadRequest()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    mvc.perform(get("/api/v1/projects").param("size", "101")).andExpect(status().isBadRequest());
    mvc.perform(get("/api/v1/projects").param("page", "-1")).andExpect(status().isBadRequest());
    mvc.perform(post("/api/v1/projects").contentType(MediaType.APPLICATION_JSON).content("{" )).andExpect(status().isBadRequest());
    create(base + "/cases", caseInput(" A "), 201);
    create(base + "/cases", caseInput("A"), 409);
    create(base + "/cases", caseInput("a"), 201);
    create(base + "/cases", caseInput(" "), 400);
    var tc = create(base + "/cases", caseInput("VERSION"), 201);
    var update = caseInput("VERSION"); update.put("lockVersion", 99);
    String path = base + "/cases/" + tc.get("id").getAsString();
    mvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(new Gson().toJson(update))).andExpect(status().isConflict());
    mvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(new Gson().toJson(caseInput("VERSION")))).andExpect(status().isBadRequest());
    mvc.perform(delete(path)).andExpect(status().isBadRequest());
    mvc.perform(delete(path).param("lockVersion", "-1")).andExpect(status().isBadRequest());
    mvc.perform(delete(path).param("lockVersion", "99")).andExpect(status().isConflict());
    create(base + "/environments", Map.of("code", "BAD", "name", "Bad", "baseUrl", "http://user:secret@example.invalid"), 400);
  }

  @Test void everyChildOperationRejectsWrongAncestry() throws Exception {
    var tc = create(base + "/cases", caseInput("OWNER"), 201);
    String otherProject = create("/api/v1/projects", named("P" + UUID.randomUUID()), 201).get("id").getAsString();
    String wrong = base.replace(project, otherProject);
    mvc.perform(get(wrong)).andExpect(status().isNotFound());
    mvc.perform(get(wrong + "/cases")).andExpect(status().isNotFound());
    mvc.perform(post(wrong + "/cases").contentType(MediaType.APPLICATION_JSON).content(new Gson().toJson(caseInput("NEW")))).andExpect(status().isNotFound());
    String path = wrong + "/cases/" + tc.get("id").getAsString();
    mvc.perform(get(path)).andExpect(status().isNotFound());
    var update = caseInput("OWNER"); update.put("lockVersion", 0);
    mvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(new Gson().toJson(update))).andExpect(status().isNotFound());
    mvc.perform(delete(path).param("lockVersion", "0")).andExpect(status().isNotFound());
    upload(wrong, book(new String[][] {{"NEW", "Title", "Step", "Result"}}), 404);
    String otherApp = create("/api/v1/projects/" + project + "/applications", named("OTHER"), 201).get("id").getAsString();
    mvc.perform(get(path.replace(otherProject, project).replace(application, otherApp))).andExpect(status().isNotFound());
  }

  @Test void multipartSuccessTemplateReimportAndAtomicSemanticFailures() throws Exception {
    byte[] file = book(new String[][] {{" I1 ", "Title", "One\nTwo", "Expected"}, {"I2", "Title", "Step", "Result"}});
    var result = upload(base, file, 201);
    assertEquals(2, result.get("importedCount").getAsInt()); assertEquals(2, count());
    upload(base, file, 422); assertEquals(2, count());
    var error = upload(base, book(new String[][] {{"FRESH", "Title", "Step", "Result"}, {"BAD", "", "Step", "Result"}}), 422);
    assertEquals(3, error.getAsJsonArray("errors").get(0).getAsJsonObject().get("row").getAsInt()); assertEquals(2, count());
    upload(base, book(new String[][] {{"DUP", "Title", "Step", "Result"}, {" DUP ", "Title", "Step", "Result"}}), 422); assertEquals(2, count());
    upload(base, book(new String[][] {{"FRESH", "Title", "Step", "Result"}, {"I1", "Title", "Step", "Result"}}), 422); assertEquals(2, count());
    var response = mvc.perform(get("/api/v1/case-import-template")).andExpect(status().isOk())
        .andExpect(header().string("Content-Disposition", "attachment; filename=case-import-template.xlsx")).andReturn();
    try (var wb = new XSSFWorkbook(new ByteArrayInputStream(response.getResponse().getContentAsByteArray()))) {
      assertEquals("Cases", wb.getSheetName(0)); assertEquals("caseCode", wb.getSheetAt(0).getRow(0).getCell(0).getStringCellValue());
    }
  }

  @Test void badFormatFormulaAndOversizeHttp() throws Exception {
    upload(base, new byte[] {1, 2, 3}, 415); assertEquals(0, count());
    upload(base, new byte[5 * 1024 * 1024 + 1], 413); assertEquals(0, count());
    byte[] formula;
    try (var wb = new XSSFWorkbook(new ByteArrayInputStream(book(new String[][] {{"FORM", "Title", "Step", "Result"}}))); var out = new ByteArrayOutputStream()) {
      wb.getSheetAt(0).getRow(1).getCell(3).setCellFormula("1+1"); wb.write(out); formula = out.toByteArray();
    }
    upload(base, formula, 422); assertEquals(0, count());
  }

  @Test void databaseConstraintFailureRollsBackWholeTransaction() {
    var existing = definition("RACE");
    service.insertCases(UUID.fromString(project), UUID.fromString(application), List.of(existing));
    assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> service.insertCases(UUID.fromString(project), UUID.fromString(application), List.of(definition("MUST_ROLLBACK"), existing)));
    assertEquals(1, count());
    assertEquals(0, jdbc.queryForObject("select count(*) from management.test_case where application_id=? and code='MUST_ROLLBACK'", Integer.class, UUID.fromString(application)));
  }

  @Test void concurrentMultipartImportsOnlyOneWinnerAndNoPartialBatch() throws Exception {
    var barrier = new CyclicBarrier(2);
    var pool = Executors.newFixedThreadPool(2);
    try {
      List<Future<Integer>> futures = new ArrayList<>();
      for (int i = 0; i < 2; i++) {
        final int worker = i;
        futures.add(pool.submit(() -> {
          byte[] bytes = book(new String[][] {{"SHARED", "Title", "Step", "Result"}, {"ONLY_" + worker, "Title", "Step", "Result"}});
          barrier.await(10, TimeUnit.SECONDS);
          return mvc.perform(multipart(base + "/cases/import").file(new MockMultipartFile("file", "cases.xlsx", "application/octet-stream", bytes))).andReturn().getResponse().getStatus();
        }));
      }
      List<Integer> statuses = List.of(futures.get(0).get(30, TimeUnit.SECONDS), futures.get(1).get(30, TimeUnit.SECONDS));
      assertEquals(1, statuses.stream().filter(s -> s == 201).count());
      assertTrue(statuses.contains(409) || statuses.contains(422));
      assertEquals(2, count());
    } finally { pool.shutdownNow(); }
  }

  @Test void migrationsRepeatWithoutChangesAndPhysicalShapeIsExact() throws Exception {
    assertTrue(jdbc.queryForObject("show server_version", String.class).startsWith("18."));
    assertEquals(5, jdbc.queryForObject("select count(*) from public.databasechangelog", Integer.class));
    var before = jdbc.queryForList("select id, md5sum, dateexecuted from public.databasechangelog order by orderexecuted");
    liquibase.afterPropertiesSet();
    assertEquals(before, jdbc.queryForList("select id, md5sum, dateexecuted from public.databasechangelog order by orderexecuted"));
    assertEquals(4, jdbc.queryForObject("select count(*) from information_schema.tables where table_schema='management'", Integer.class));
    assertEquals(0, jdbc.queryForObject("select count(*) from information_schema.columns where table_schema='management' and is_nullable='YES'", Integer.class));
    assertEquals(3, jdbc.queryForObject("select count(*) from information_schema.table_constraints where constraint_schema='management' and constraint_type='FOREIGN KEY'", Integer.class));
    assertEquals(4, jdbc.queryForObject("select count(*) from information_schema.table_constraints where constraint_schema='management' and constraint_type='UNIQUE'", Integer.class));
  }

  @Test void realLoopbackHttpMultipartAndSizeResolver() throws Exception {
    var client = java.net.http.HttpClient.newHttpClient();
    String host = "http://127.0.0.1:" + port;
    var template = client.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(host + "/api/v1/case-import-template")).GET().build(), java.net.http.HttpResponse.BodyHandlers.ofByteArray());
    assertEquals(200, template.statusCode());
    try (var wb = new XSSFWorkbook(new ByteArrayInputStream(template.body()))) { assertEquals("Cases", wb.getSheetName(0)); }
    String boundary = "req003boundary";
    for (int size : new int[] {0, 5 * 1024 * 1024 + 1}) {
      byte[] bytes = size == 0 ? book(new String[][] {{"HTTP", "Title", "Step", "Result"}}) : new byte[size];
      var out = new ByteArrayOutputStream();
      out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"cases.xlsx\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
      out.write(bytes);
      out.write(("\r\n--" + boundary + "--\r\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
      var request = java.net.http.HttpRequest.newBuilder(java.net.URI.create(host + base + "/cases/import"))
          .header("Content-Type", "multipart/form-data; boundary=" + boundary).POST(java.net.http.HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())).build();
      var response = client.send(request, java.net.http.HttpResponse.BodyHandlers.ofString());
      assertEquals(size == 0 ? 201 : 413, response.statusCode());
    }
    assertEquals(1, count());
  }

  private int count() { return jdbc.queryForObject("select count(*) from management.test_case where application_id=?", Integer.class, UUID.fromString(application)); }
  private JsonObject create(String path, Object body, int status) throws Exception {
    return json(mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(new Gson().toJson(body))).andExpect(status().is(status)).andReturn());
  }
  private JsonObject upload(String path, byte[] bytes, int status) throws Exception {
    return json(mvc.perform(multipart(path + "/cases/import").file(new MockMultipartFile("file", "arbitrary.xlsx", "application/octet-stream", bytes))).andExpect(status().is(status)).andReturn());
  }
  private static JsonObject json(MvcResult result) throws Exception { return JsonParser.parseString(result.getResponse().getContentAsString()).getAsJsonObject(); }
  private static Map<String, Object> named(String code) { return new HashMap<>(Map.of("code", code, "name", "Synthetic name")); }
  private static Map<String, Object> caseInput(String code) { return new HashMap<>(Map.of("code", code, "title", "Synthetic title", "instructions", "One\nTwo", "expectedText", "Expected")); }
  private static Definition definition(String code) { return new Definition(code, null, null, "Title", "Step", "Expected"); }
  private static byte[] book(String[][] values) throws IOException {
    try (var wb = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
      var sheet = wb.createSheet("Cases"); var header = sheet.createRow(0);
      String[] headers = {"caseCode", "title", "instructions", "expectedText"};
      for (int c = 0; c < 4; c++) header.createCell(c).setCellValue(headers[c]);
      for (int r = 0; r < values.length; r++) { var row = sheet.createRow(r + 1); for (int c = 0; c < 4; c++) row.createCell(c).setCellValue(values[r][c]); }
      wb.write(out); return out.toByteArray();
    }
  }
}
