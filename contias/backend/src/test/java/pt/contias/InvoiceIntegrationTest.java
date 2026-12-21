package pt.contias;

import java.time.LocalDate;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import java.io.ByteArrayOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class InvoiceIntegrationTest {
    @Test
    void searchesSelectableCategoriesInCodeOrder() throws Exception {
        assertCategoryCodes(" AGUA ", "6243");
        assertCategoryCodes("a\u0301gua", "6243");
        assertCategoryCodes("243", "6243");
        assertCategoryCodes("625", "625", "6251", "6252", "6253", "6258");
        assertCategoryCodes("rrenos", "421", "431");
        assertCategoryCodes("Compras");
        assertCategoryCodes("%");
        assertCategoryCodes("_");
    }

    private void assertCategoryCodes(String query, String... codes) throws Exception {
        mvc.perform(get("/api/categories").param("q", query))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories[*].code").value(org.hamcrest.Matchers.equalTo(java.util.List.of(codes))))
                .andExpect(jsonPath("$.maxFileBytes").isNumber());
    }

    @Test
    void blankSearchPreservesTheFullCatalog() throws Exception {
        var catalog = mvc.perform(get("/api/categories")).andExpect(status().isOk())
                .andExpect(jsonPath("$.categories[0].code").value("31"))
                .andReturn().getResponse().getContentAsString();
        var blank = mvc.perform(get("/api/categories").param("q", "  ")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertEquals(catalog, blank);
    }

    @Test
    void previewNewAndStoredPdfWithoutMutatingInvoice() throws Exception {
        var bytes = InvoiceExtractionTest.pdf(false);
        var file = new MockMultipartFile("file", "fatura.pdf", "application/pdf", bytes);
        var expected = org.springframework.test.web.servlet.result.MockMvcResultMatchers
                .jsonPath("$.text").value("Primeira\n\nUltima");
        mvc.perform(multipart("/api/invoices/extract").file(file)).andExpect(expected);
        assertTrue(service.list(0).items().isEmpty());
        mvc.perform(multipart("/api/invoices/upload").file(fields(VALID)).file(file))
                .andExpect(status().isCreated());
        long id = service.list(0).items().getFirst().id();
        mvc.perform(multipart("/api/invoices/" + id + "/extract")).andExpect(expected);
        assertNull(service.details(id).extractText());
        mvc.perform(multipart("/api/invoices/extract")).andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/invoices/-1/extract")).andExpect(status().isNotFound());
    }

    private static final PostgreSQLContainer DATABASE = new PostgreSQLContainer("postgres:17");
    private static final String VALID = """
            {"issueDate":"2040-01-19","total":"0.01","issuer":"Loja","description":"Luz",
             "categories":["6241","6243"],"taxId":"IE00123A"}
            """;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        DATABASE.start();
        registry.add("spring.datasource.url", DATABASE::getJdbcUrl);
        registry.add("spring.datasource.username", DATABASE::getUsername);
        registry.add("spring.datasource.password", DATABASE::getPassword);
    }

    private final InvoiceService service;
    private final JdbcClient db;
    private MockMvc mvc;

    @Autowired
    InvoiceIntegrationTest(InvoiceService service, JdbcClient db) {
        this.service = service;
        this.db = db;
    }

    @BeforeEach
    void prepare(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        db.sql("truncate invoice cascade").update();
    }

    private MockMultipartFile fields(String json) {
        return new MockMultipartFile("invoice", "data.json", "application/json", json.getBytes());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "1.234", "xyz", "0.00"})
    void rejectsInvalidTotals(String total) throws Exception {
        reject(VALID.replace("0.01", total));
    }

    private void reject(String input) throws Exception {
        mvc.perform(multipart("/api/invoices").file(fields(input))).andExpect(status().isBadRequest());
        assertTrue(service.list(0).items().isEmpty());
    }

    @Test
    void rejectsInvalidInput() throws Exception {
        reject(VALID.replace("2040-01-19", "2040-02-31"));
        reject(VALID.replace("Loja", "  "));
        reject(VALID.replace("Luz", " "));
        reject(VALID.replace("6243", "624"));
        reject(VALID.replace("6243", "not-a-code"));
    }

    @Test
    void acceptsRepeatedManualEntries() throws Exception {
        for (int i = 0; i < 2; i++) {
            mvc.perform(multipart("/api/invoices").file(fields(VALID))).andExpect(status().isCreated());
        }
        var items = service.list(0).items();
        assertEquals(2, items.size());
        assertTrue(items.getFirst().id() > items.getLast().id());
        assertEquals("IE00123A", service.details(items.getFirst().id()).taxId());
    }

    @Test
    void rejectsMissingOrMultipleFiles() throws Exception {
        var file = new MockMultipartFile("file", "x.pdf", "application/pdf", new byte[]{1});
        mvc.perform(multipart("/api/invoices/upload").file(fields(VALID))).andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/invoices").file(fields(VALID)).file(file).file(file))
                .andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/invoices").file(fields(VALID)).file(file))
                .andExpect(status().isUnsupportedMediaType());
        assertTrue(service.list(0).items().isEmpty());
    }

    private InvoiceInput entry(String issuer, InvoiceInput.FileAction action, String text) {
        return new InvoiceInput(LocalDate.now(), "1.00", issuer, null, null, "Luz", Set.of("6241"), text, action);
    }

    @Test
    void roundTripsMultipagePdfAndPreservesItOnEdit() throws Exception {
        var buffer = new ByteArrayOutputStream();
        try (var pdf = new PDDocument()) {
            pdf.addPage(new PDPage());
            pdf.addPage(new PDPage());
            pdf.save(buffer);
        }
        var file = new MockMultipartFile("file", "fatura.pdf", "application/pdf", buffer.toByteArray());
        var input = VALID.replaceFirst("}", ",\"extractText\":\"Texto\"}");
        mvc.perform(multipart("/api/invoices/upload").file(fields(input)).file(file))
                .andExpect(status().isCreated());
        long id = service.list(0).items().getFirst().id();
        service.edit(id, entry("Novo", InvoiceInput.FileAction.KEEP, null), null);
        assertArrayEquals(buffer.toByteArray(), service.file(id).content());
        assertEquals("Novo", service.details(id).issuer());
        assertNull(service.details(id).extractText());
    }

    @Test
    void uploadAllowsMissingTextAndReplacesAtomically() throws Exception {
        var file = new Document("original.pdf", "application/pdf", new byte[]{1, 2});
        long id = service.create(entry("Loja", null, null), file, true);
        var replacement = entry("Changed", InvoiceInput.FileAction.REPLACE, null);
        var bad = new Document(null, "application/pdf", new byte[]{3});
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> service.edit(id, replacement, bad));
        assertEquals("Loja", service.details(id).issuer());
        assertArrayEquals(file.content(), service.file(id).content());

        var edit = VALID.replaceFirst("}", ",\"fileAction\":\"REPLACE\"}");
        var invalid = new MockMultipartFile("file", "bad.png", "image/png", new byte[]{0});
        mvc.perform(multipart(HttpMethod.PUT, "/api/invoices/" + id).file(fields(edit)).file(invalid))
                .andExpect(status().isUnsupportedMediaType());
        assertArrayEquals(file.content(), service.file(id).content());
    }

    @Test
    void deletionRollsBackOnFailureAndPreservesSharedCategories() {
        var file = new Document("original.pdf", "application/pdf", new byte[]{1, 2});
        long id = service.create(entry("Loja", null, "Text"), file, true);
        long other = service.create(entry("Loja", null, null), null, false);
        db.sql("create table deletion_guard(id bigint references invoice)").update();
        try {
            db.sql("insert into deletion_guard values (?)").param(id).update();
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> service.delete(id));
            assertArrayEquals(file.content(), service.file(id).content());
            assertEquals(Set.of("6241"), service.details(id).categories());
        } finally {
            db.sql("drop table deletion_guard").update();
        }
        service.delete(id);
        assertThrows(MissingInvoice.class, () -> service.file(id));
        assertThrows(MissingInvoice.class, () -> service.details(id));
        assertEquals(Set.of("6241"), service.details(other).categories());
        assertEquals(1L, db.sql("select count(*) from invoice_category").query(Long.class).single());
    }
}
