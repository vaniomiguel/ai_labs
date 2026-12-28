package pt.contias;

import java.io.ByteArrayOutputStream;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.postgresql.PostgreSQLContainer;
import pt.contias.domain.AutofillResult;
import pt.contias.domain.Document;
import pt.contias.dto.InvoiceInput;
import pt.contias.entity.Invoice;
import pt.contias.exception.ExtractionFailed;
import pt.contias.exception.InvalidInvoice;
import pt.contias.exception.MissingInvoice;
import pt.contias.logging.InvoiceFlowLog;
import pt.contias.repository.InvoiceQueue;
import pt.contias.scheduling.InvoiceWorker;
import pt.contias.service.InvoiceProcessor;
import pt.contias.service.InvoiceService;
import pt.contias.service.autofill.InvoiceAutofill;
import pt.contias.service.extraction.InvoiceExtraction;
import pt.contias.support.FlowCapture;
import pt.contias.support.TestDocuments;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "invoice.worker.enabled=false")
class InvoiceIntegrationTest {
    @RegisterExtension
    final FlowCapture logs = new FlowCapture();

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
        var bytes = TestDocuments.pdf(false);
        var file = new MockMultipartFile("file", "fatura.pdf", "application/pdf", bytes);
        var expected = org.springframework.test.web.servlet.result.MockMvcResultMatchers
                .jsonPath("$.text").value("Primeira\n\nUltima");
        mvc.perform(multipart("/api/invoices/extract").file(file)).andExpect(expected);
        assertTrue(service.list(0, false).items().isEmpty());
        mvc.perform(multipart("/api/invoices").file(fields(VALID)).file(file))
                .andExpect(status().isCreated());
        long id = service.list(0, false).items().getFirst().id();
        mvc.perform(multipart("/api/invoices/" + id + "/extract")).andExpect(expected);
        assertNull(service.details(id).extractText());
        assertTrue(logs.messages().getFirst().startsWith("request="));
        assertEquals(List.of("SAVED", "EXTRACTION_STARTED", "OCR_SKIPPED", "EXTRACTION_FINISHED"), logs.events(id));
        assertFalse(logs.messages().toString().contains("fatura.pdf"));
        mvc.perform(multipart("/api/invoices/extract")).andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/invoices/-1/extract")).andExpect(status().isNotFound());
    }

    private static final PostgreSQLContainer DATABASE = new PostgreSQLContainer("postgres:17");
    private static final String VALID = """
            {"action":"ACCEPT","issueDate":"2040-01-19","total":"0.01","issuer":"Loja","description":"Luz",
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
    private final InvoiceFlowLog flow;
    private final JdbcClient db;
    private MockMvc mvc;
    private final DataSource source;
    private final InvoiceExtraction extraction = mock(InvoiceExtraction.class);
    private final InvoiceAutofill autofill = mock(InvoiceAutofill.class);

    @Autowired
    InvoiceIntegrationTest(InvoiceService service, JdbcClient db, DataSource source, InvoiceFlowLog flow) {
        this.source = source;
        this.flow = flow;
        this.service = service;
        this.db = db;
    }

    @BeforeEach
    void prepare(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        db.sql("truncate invoice cascade").update();
    }

    private long upload(String name) throws Exception {
        var file = new MockMultipartFile("file", name, "application/pdf", TestDocuments.pdf(false));
        mvc.perform(multipart("/api/invoices/upload").file(file)).andExpect(status().isCreated());
        var row = service.list(0, true).items().getFirst();
        assertEquals(Invoice.Status.WAITING, row.status());
        assertEquals(name, row.filename());
        assertNull(row.lastSavedAt());
        return row.id();
    }

    @Test
    void filtersBeforePaginationAndShowsOriginalFilename() throws Exception {
        long id = upload("pending.pdf");
        for (int i = 0; i < 26; i++) service.create(entry("Saved", null, null), null);
        assertTrue(service.list(0, false).more());
        mvc.perform(get("/api/invoices").param("pending", "true"))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value((int) id))
                .andExpect(jsonPath("$.items[0].status").value("WAITING"))
                .andExpect(jsonPath("$.items[0].attached").value(true))
                .andExpect(jsonPath("$.items[0].filename").value("pending.pdf"))
                .andExpect(jsonPath("$.more").value(false));
    }

    private void assertRestricted(long id) throws Exception {
        var url = "/api/invoices/" + id;
        mvc.perform(get(url)).andExpect(status().isConflict());
        mvc.perform(get(url + "/file")).andExpect(status().isConflict());
        mvc.perform(multipart(url + "/extract")).andExpect(status().isConflict());
        var edit = VALID.replaceFirst("}", ",\"fileAction\":\"KEEP\"}");
        mvc.perform(multipart(HttpMethod.PUT, url).file(fields(edit))).andExpect(status().isConflict());
        mvc.perform(delete(url)).andExpect(status().isConflict());
        assertTrue(logs.messages().contains("invoice=" + id + " UPDATE_FAILED httpStatus=409"));
    }

    private InvoiceWorker worker() {
        return worker(extraction);
    }

    private InvoiceWorker worker(InvoiceExtraction reader) {
        return worker(reader, Duration.ofMinutes(5));
    }

    private InvoiceWorker worker(InvoiceExtraction reader, Duration aiTimeout) {
        return new InvoiceWorker(new InvoiceQueue(source), new InvoiceProcessor(reader, autofill, flow, aiTimeout));
    }

    @Test
    void tracesMixedPdfFromUploadThroughReviewAndEdit() throws Exception {
        var document = new Document("private.pdf", "application/pdf", TestDocuments.pdf(true));
        long id = service.enqueue(document);
        var reader = new InvoiceExtraction(image -> "private scan");
        when(autofill.review(anyString(), eq("private.pdf"), any()))
                .thenReturn(new AutofillResult(Map.of("issuer", "private issuer"), Map.of(), Map.of()));
        worker(reader).processNext();
        assertEquals(Invoice.Status.TO_REVIEW, service.details(id).status());
        var input = entry("private issuer", InvoiceInput.FileAction.KEEP, "private text");
        service.edit(id, input, null);
        service.edit(id, entry("private issuer", InvoiceInput.FileAction.KEEP, "private text", InvoiceInput.Action.SAVE), null);

        assertEquals(List.of("UPLOADED", "PROCESSING", "EXTRACTION_STARTED", "OCR_STARTED", "OCR_FINISHED",
                "EXTRACTION_FINISHED", "AI_STARTED", "AI_FINISHED", "TO_REVIEW", "SAVED", "EDITED"), logs.events(id));
        assertEquals("invoice=" + id + " UPLOADED status=WAITING", logs.messages().getFirst());
        assertEquals("invoice=" + id + " EDITED status=ACCEPTED", logs.messages().getLast());
        assertFalse(logs.messages().toString().contains("private"));
    }

    @Test
    void acceptsCompleteReviewOnceWithoutChangingInvoiceData() throws Exception {
        long id = upload("review.pdf");
        String url = "/api/invoices/" + id + "/accept";
        mvc.perform(post(url)).andExpect(status().isConflict());
        when(extraction.extractForUpload(any(), any())).thenReturn("text");
        var fields = Map.of("issuer", "Loja", "total", "10.30", "issueDate", "2026-02-19", "description", "Luz");
        when(autofill.review(eq("text"), eq("review.pdf"), any())).thenReturn(new AutofillResult(fields, Map.of(), Map.of("6243", "text")));
        worker().processNext();
        mvc.perform(post(url)).andExpect(status().isBadRequest());
        assertEquals(Invoice.Status.TO_REVIEW, service.details(id).status());
        db.sql("insert into invoice_category values (?, '6241')").param(id).update();

        mvc.perform(post(url)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.suggestions").isEmpty())
                .andExpect(jsonPath("$.file.filename").value("review.pdf"));
        var saved = service.details(id);
        assertNotNull(saved.lastSavedAt());
        assertEquals("text", saved.extractText());
        assertEquals("10.30", saved.total());
        assertEquals(Set.of("6241"), saved.categories());
        assertEquals("SAVED", logs.events(id).getLast());
        mvc.perform(post(url)).andExpect(status().isBadRequest());
        assertEquals(saved, service.details(id));
    }

    @Test
    void uploadIsLockedUntilReviewAndEachValidSaveUpdatesTime() throws Exception {
        long id = upload("a.pdf");
        assertRestricted(id);
        when(extraction.extractForUpload(any(), any())).thenReturn("text");
        when(autofill.review(eq("text"), eq("a.pdf"), any())).thenReturn(new AutofillResult(Map.of("issuer", "Loja", "total", "10.30"),
                Map.of("6241", "text", "6243", "text"), Map.of("6233", "text")));
        worker().processNext();
        assertEquals(id, service.list(0, true).items().getFirst().id());
        var draft = service.details(id);
        assertEquals(Invoice.Status.TO_REVIEW, draft.status());
        assertNull(draft.lastSavedAt());
        assertEquals("Loja", draft.issuer());
        assertEquals(Set.of("6241", "6243"), draft.categories());
        assertEquals(Map.of("6233", "text"), draft.suggestions());
        assertEquals("10.30", draft.total());
        assertNull(draft.issueDate());
        String invalid = VALID.replace("6243", "bad").replaceFirst("}", ",\"fileAction\":\"KEEP\"}");
        mvc.perform(multipart(HttpMethod.PUT, "/api/invoices/" + id).file(fields(invalid)))
                .andExpect(status().isBadRequest());
        assertEquals(Invoice.Status.TO_REVIEW, service.details(id).status());
        var edit = entry("Updated", InvoiceInput.FileAction.KEEP, "text");
        service.edit(id, edit, null);
        var saved = service.details(id);
        assertEquals(Invoice.Status.ACCEPTED, saved.status());
        assertNotNull(saved.lastSavedAt());
        assertTrue(saved.suggestions().isEmpty());
        service.edit(id, entry("Updated", InvoiceInput.FileAction.KEEP, "text", InvoiceInput.Action.SAVE), null);
        assertTrue(service.details(id).lastSavedAt().isAfter(saved.lastSavedAt()));
        assertEquals(List.of("UPLOADED", "UPDATE_FAILED", "PROCESSING", "AI_STARTED", "AI_FINISHED", "TO_REVIEW",
                "UPDATE_FAILED", "SAVED", "EDITED"), logs.events(id));
    }

    @Test
    void reviewEditsKeepSuggestionsOnlyWhileTheSourceIsUnchanged() throws Exception {
        long id = upload("suggestions.pdf");
        when(extraction.extractForUpload(any(), any())).thenReturn("text");
        when(autofill.review(eq("text"), eq("suggestions.pdf"), any())).thenReturn(new AutofillResult(Map.of(), Map.of(), Map.of("6243", "text")));
        worker().processNext();
        var keep = InvoiceInput.FileAction.KEEP;
        var save = InvoiceInput.Action.SAVE;
        assertThrows(InvalidInvoice.class, () -> service.edit(id, entry(" ", keep, "text", save), null));
        service.edit(id, entry("Loja", keep, "text", save), null);
        assertEquals(Map.of("6243", "text"), service.details(id).suggestions());
        assertEquals(Invoice.Status.TO_REVIEW, service.details(id).status());
        service.edit(id, entry("Loja", keep, "corrected", save), null);
        assertTrue(service.details(id).suggestions().isEmpty());
    }

    @Test
    void failuresReleaseQueueAndKeepAvailableData() throws Exception {
        long first = upload("a.pdf");
        long second = upload("b.pdf");
        when(extraction.extractForUpload(any(), any()))
                .thenThrow(new ExtractionFailed(new java.util.concurrent.TimeoutException())).thenReturn("OCR text");
        when(autofill.review(eq("OCR text"), eq("b.pdf"), any())).thenThrow(new ExtractionFailed("AI"));
        worker().processNext();
        verifyNoInteractions(autofill);
        assertEquals(Invoice.ProcessingError.OCR, service.details(first).processingError());
        assertNull(service.details(first).total());
        assertEquals(Invoice.Status.TO_REVIEW, service.details(first).status());
        assertEquals(second, service.list(0, true).items().getFirst().id());
        worker().processNext();
        assertEquals("OCR text", service.details(second).extractText());
        assertEquals(Invoice.Status.TO_REVIEW, service.details(second).status());
        assertNull(service.details(second).issuer());
        assertEquals("b.pdf", service.file(second).filename());
        assertTrue(logs.events(first).contains("AI_SKIPPED"));
        assertTrue(logs.events(second).contains("AI_FAILED"));
    }

    @Test
    void aiDeadlinePreservesTimedOutInvoiceAndAllowsNextInvoiceToFinish() throws Exception {
        long first = upload("stalled.pdf");
        long second = upload("slow.pdf");
        var interrupted = new CountDownLatch(1);
        when(extraction.extractForUpload(any(), any())).thenReturn("OCR text");
        when(autofill.review(eq("OCR text"), eq("stalled.pdf"), any())).thenAnswer(call -> {
            try {
                Thread.sleep(Duration.ofSeconds(5));
                return AutofillResult.EMPTY;
            } catch (InterruptedException failure) {
                interrupted.countDown();
                throw failure;
            }
        });
        when(autofill.review(eq("OCR text"), eq("slow.pdf"), any())).thenAnswer(call -> {
            Thread.sleep(Duration.ofMillis(20));
            return new AutofillResult(Map.of("issuer", "Loja"), Map.of(), Map.of());
        });

        var worker = worker(extraction, Duration.ofSeconds(1));
        worker.processNext();
        assertTrue(interrupted.await(1, TimeUnit.SECONDS));
        var timedOut = service.details(first);
        assertEquals(Invoice.Status.TO_REVIEW, timedOut.status());
        assertEquals(Invoice.ProcessingError.AI, timedOut.processingError());
        assertEquals("OCR text", timedOut.extractText());
        assertTrue(logs.messages().stream()
                .anyMatch(line -> line.startsWith("invoice=" + first + " AI_FAILED reason=TIMEOUT ")));

        worker.processNext();
        var completed = service.details(second);
        assertEquals(Invoice.Status.TO_REVIEW, completed.status());
        assertNull(completed.processingError());
        assertEquals("Loja", completed.issuer());
        service.retry(first);
        assertTrue(service.list(0, true).items().stream()
                .anyMatch(invoice -> invoice.id() == first && invoice.status() == Invoice.Status.WAITING));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void successfulEmptyExtractionUsesFilenameWithoutWarningOrRetry(String text) throws Exception {
        String filename = "20261215_EDP_Eletricidade.pdf";
        long id = upload(filename);
        when(extraction.extractForUpload(any(), any())).thenReturn(text);
        var hints = Map.of("issueDate", "2026-12-15", "description", "Eletricidade");
        when(autofill.review(anyString(), eq(filename), any())).thenReturn(new AutofillResult(hints, Map.of(), Map.of()));

        worker().processNext();
        var draft = service.details(id);
        assertEquals(Invoice.Status.TO_REVIEW, draft.status());
        assertNull(draft.processingError());
        assertTrue(draft.extractText() == null || draft.extractText().isBlank());
        assertEquals(LocalDate.of(2026, 12, 15), draft.issueDate());
        assertEquals("Eletricidade", draft.description());
        assertThrows(InvalidInvoice.class, () -> service.retry(id));
        verify(autofill).review(anyString(), eq(filename), any());
        verifyNoMoreInteractions(autofill);
    }

    @Test
    void filenameAnalysisFailureAllowsRetry() throws Exception {
        long id = upload("20261215_EDP.pdf");
        when(extraction.extractForUpload(any(), any())).thenReturn("");
        when(autofill.review(eq(""), eq("20261215_EDP.pdf"), any())).thenThrow(new ExtractionFailed("offline"));
        worker().processNext();
        assertEquals(Invoice.ProcessingError.AI, service.details(id).processingError());
        service.retry(id);
        assertEquals(Invoice.Status.WAITING, service.list(0, true).items().getFirst().status());
    }

    @Test
    void retriesAiUsingExistingTextAndOnlyFillsMissingValues() throws Exception {
        long id = upload("ai.pdf");
        String url = "/api/invoices/" + id;
        when(extraction.extractForUpload(any(), any())).thenReturn("text");
        when(autofill.review(eq("text"), eq("ai.pdf"), any())).thenThrow(new ExtractionFailed("offline"))
                .thenThrow(new ExtractionFailed("offline"))
                .thenReturn(new AutofillResult(Map.of("issuer", "Other", "total", "5.00", "number", "FT 12"),
                        Map.of("6241", "text"), Map.of()));
        worker().processNext();
        mvc.perform(get(url)).andExpect(jsonPath("$.processingError").value("AI"));
        for (boolean pending : List.of(true, false)) {
            mvc.perform(get("/api/invoices").param("pending", String.valueOf(pending)))
                    .andExpect(jsonPath("$.items[0].processingError").value("AI"));
        }
        service.edit(id, new InvoiceInput(null, "12", "Manual", null, null, null, Set.of("6243"),
                "text", InvoiceInput.FileAction.KEEP, InvoiceInput.Action.SAVE), null);
        var savedAt = service.details(id).lastSavedAt();
        assertNotNull(savedAt);
        mvc.perform(post(url + "/retry")).andExpect(status().isAccepted());
        mvc.perform(post(url + "/retry")).andExpect(status().isConflict());
        worker().processNext();
        assertEquals(Invoice.ProcessingError.AI, service.details(id).processingError());
        service.retry(id);
        worker().processNext();
        verify(extraction, times(1)).extractForUpload(any(), any());
        var review = service.details(id);
        assertEquals(savedAt, review.lastSavedAt());
        assertEquals("Manual", review.issuer());
        assertEquals("12.00", review.total());
        assertEquals("FT 12", review.number());
        assertEquals(Set.of("6243"), review.categories());
        assertEquals(Map.of("6241", "text"), review.suggestions());
        assertNull(review.processingError());
        assertEquals(id, service.list(0, true).items().getFirst().id());
        mvc.perform(post(url + "/retry")).andExpect(status().isBadRequest());
    }

    @Test
    void retriesOcrBeforeAiAndClearsWarningOnManualSave() throws Exception {
        long id = upload("ocr.pdf");
        when(extraction.extractForUpload(any(), any())).thenThrow(new ExtractionFailed("OCR")).thenReturn("text");
        when(autofill.review(eq("text"), eq("ocr.pdf"), any())).thenThrow(new ExtractionFailed("offline"));
        worker().processNext();
        assertEquals(Invoice.ProcessingError.OCR, service.details(id).processingError());
        service.retry(id);
        worker().processNext();
        verify(extraction, times(2)).extractForUpload(any(), any());
        assertEquals(Invoice.ProcessingError.AI, service.details(id).processingError());
        service.edit(id, entry("Manual", InvoiceInput.FileAction.KEEP, "text"), null);
        assertNull(service.details(id).processingError());
        assertTrue(service.list(0, true).items().isEmpty());
        assertThrows(InvalidInvoice.class, () -> service.retry(id));
    }

    @Test
    void failedSuggestionWriteRollsBackReviewAndSelections() throws Exception {
        long id = upload("rollback.pdf");
        when(extraction.extractForUpload(any(), any())).thenReturn("text");
        when(autofill.review(eq("text"), eq("rollback.pdf"), any())).thenReturn(new AutofillResult(
                Map.of("issuer", "Loja"), Map.of("6241", "text"), Map.of("invalid", "text")));
        worker().processNext();
        var draft = service.details(id);
        assertEquals(Invoice.ProcessingError.PROCESSING, draft.processingError());
        assertNull(draft.issuer());
        assertTrue(draft.categories().isEmpty());
    }

    @Test
    void skipsReviewWhenInvoiceLeavesProcessingDuringExtraction() throws Exception {
        long id = upload("changed.pdf");
        when(extraction.extractForUpload(any(), any())).thenAnswer(call -> {
            db.sql("update invoice set status = 'TO_REVIEW', extract_text = 'updated' where id = ?")
                    .param(id).update();
            return "obsolete";
        });

        when(autofill.review(eq("obsolete"), eq("changed.pdf"), any())).thenReturn(new AutofillResult(
                Map.of(), Map.of("6241", "obsolete"), Map.of("6243", "obsolete")));
        worker().processNext();

        assertTrue(service.details(id).categories().isEmpty());
        assertTrue(service.details(id).suggestions().isEmpty());
        assertEquals("updated", service.details(id).extractText());
        assertTrue(logs.events(id).contains("REVIEW_SKIPPED"));
    }

    @Test
    void unexpectedErrorReleasesNextInvoice() throws Exception {
        when(autofill.review(eq("text"), eq("next.pdf"), any())).thenReturn(AutofillResult.EMPTY);
        long first = upload("broken.pdf");
        long second = upload("next.pdf");
        when(extraction.extractForUpload(any(), any())).thenThrow(new IllegalStateException()).thenReturn("text");
        worker().processNext();
        assertEquals(Invoice.ProcessingError.PROCESSING, service.details(first).processingError());
        worker().processNext();
        assertEquals("text", service.details(second).extractText());
        assertEquals(first, service.list(0, true).items().getLast().id());
    }

    @Test
    void onlyOneWorkerRunsAndInterruptedAiRestartsFromOcr() throws Exception {
        long first = upload("a.pdf");
        var started = new CountDownLatch(1);
        when(extraction.extractForUpload(any(), any())).thenAnswer(call -> call.getArgument(0, Document.class).filename());
        when(autofill.review(eq("b.pdf"), eq("b.pdf"), any())).thenReturn(AutofillResult.EMPTY);
        when(autofill.review(eq("a.pdf"), eq("a.pdf"), any())).thenAnswer(call -> {
            started.countDown();
            new CountDownLatch(1).await(15, TimeUnit.SECONDS);
            return AutofillResult.EMPTY;
        }).thenReturn(new AutofillResult(Map.of("issuer", "Recovered"), Map.of(), Map.of()));
        var running = new java.util.concurrent.FutureTask<Void>(() -> {
            worker().processNext();
            return null;
        });
        var thread = Thread.startVirtualThread(running);
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            upload("b.pdf");
            upload("c.pdf");
            worker().processNext();
            assertRestricted(first);
            verify(extraction, times(1)).extractForUpload(any(), any());
        } finally {
            thread.interrupt();
            running.get(5, TimeUnit.SECONDS);
        }
        assertEquals(Invoice.Status.PROCESSING, service.list(0, true).items().getLast().status());
        worker().processNext();
        assertEquals("Recovered", service.details(first).issuer());
        assertEquals(List.of("UPLOADED", "PROCESSING", "AI_STARTED", "UPDATE_FAILED", "AI_FAILED",
                "PROCESSING_INTERRUPTED",
                "RETRY", "AI_STARTED", "AI_FINISHED", "TO_REVIEW"), logs.events(first));
        verify(extraction, times(2)).extractForUpload(argThat(file -> file.filename().equals("a.pdf")), any());
        worker().processNext();
        assertEquals("c.pdf", service.list(0, true).items().getFirst().filename());
        assertEquals(3, service.list(0, true).items().size());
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
        assertTrue(service.list(0, false).items().isEmpty());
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
    void savesPartialAndCompleteReviewsUntilExplicitAcceptance() throws Exception {
        reject("""
                {"action":"SAVE","issuer":"   "}
                """);
        reject("""
                {"action":"SAVE","issuer":"Loja","total":"0"}
                """);
        var partial = """
                {"action":"SAVE","issuer":"Loja"}
                """;
        mvc.perform(multipart("/api/invoices").file(fields(partial))).andExpect(status().isCreated());
        long id = service.list(0, true).items().getFirst().id();
        var draft = service.details(id);
        assertEquals(Invoice.Status.TO_REVIEW, draft.status());
        assertNotNull(draft.lastSavedAt());
        assertNull(draft.total());
        assertTrue(draft.categories().isEmpty());
        String url = "/api/invoices/" + id;
        String edit = VALID.replaceFirst("}", ",\"fileAction\":\"KEEP\"}");
        mvc.perform(multipart(HttpMethod.PUT, url).file(fields(edit.replace("ACCEPT", "SAVE"))))
                .andExpect(status().isNoContent());
        assertEquals(Invoice.Status.TO_REVIEW, service.details(id).status());
        assertTrue(service.details(id).lastSavedAt().isAfter(draft.lastSavedAt()));
        mvc.perform(multipart(HttpMethod.PUT, url).file(fields(edit.replace("Loja", "Updated"))))
                .andExpect(status().isNoContent());
        var accepted = service.details(id);
        assertEquals("Updated", accepted.issuer());
        assertEquals(Invoice.Status.ACCEPTED, accepted.status());
        assertTrue(service.list(0, true).items().isEmpty());
        String stale = partial.replaceFirst("}", ",\"fileAction\":\"KEEP\"}");
        mvc.perform(multipart(HttpMethod.PUT, url).file(fields(stale))).andExpect(status().isBadRequest());
        assertEquals(accepted, service.details(id));
    }

    @Test
    void rejectsIncompleteAcceptanceWithoutReplacingTheOriginal() throws Exception {
        var file = new Document("original.pdf", "application/pdf", new byte[]{1, 2});
        long id = service.create(entry("Loja", null, null, InvoiceInput.Action.SAVE), file);
        var original = service.details(id);
        var replacement = new MockMultipartFile("file", "new.pdf", "application/pdf", TestDocuments.pdf(false));
        var input = """
                {"issuer":"Changed","action":"ACCEPT","fileAction":"REPLACE"}
                """;
        mvc.perform(multipart(HttpMethod.PUT, "/api/invoices/" + id).file(fields(input)).file(replacement))
                .andExpect(status().isBadRequest());
        assertEquals(original, service.details(id));
        assertArrayEquals(file.content(), service.file(id).content());
    }

    @Test
    void acceptsRepeatedManualEntries() throws Exception {
        for (int i = 0; i < 2; i++) {
            mvc.perform(multipart("/api/invoices").file(fields(VALID))).andExpect(status().isCreated());
        }
        var items = service.list(0, false).items();
        assertEquals(2, items.size());
        assertTrue(items.getFirst().id() > items.getLast().id());
        assertEquals("IE00123A", service.details(items.getFirst().id()).taxId());
        assertEquals(List.of("SAVED"), logs.events(items.getFirst().id()));
        assertFalse(logs.messages().toString().contains("IE00123A"));
    }

    @Test
    void rejectsMissingOrMultipleFiles() throws Exception {
        var file = new MockMultipartFile("file", "x.pdf", "application/pdf", new byte[]{1});
        mvc.perform(multipart("/api/invoices/upload")).andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/invoices/upload").file(file).file(file)).andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/invoices/upload").file(file)).andExpect(status().isUnsupportedMediaType());
        mvc.perform(multipart("/api/invoices").file(fields(VALID)).file(file).file(file))
                .andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/invoices").file(fields(VALID)).file(file))
                .andExpect(status().isUnsupportedMediaType());
        assertTrue(service.list(0, false).items().isEmpty());
    }

    @Test
    void rolledBackCreationDoesNotReportSuccess(@Autowired PlatformTransactionManager transactions) {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            service.create(entry("Private", null, null), null);
            status.setRollbackOnly();
        });
        assertTrue(logs.messages().isEmpty());
        assertTrue(service.list(0, false).items().isEmpty());
    }

    private InvoiceInput entry(String issuer, InvoiceInput.FileAction action, String text) {
        return entry(issuer, action, text, InvoiceInput.Action.ACCEPT);
    }

    private InvoiceInput entry(String issuer, InvoiceInput.FileAction file, String text, InvoiceInput.Action action) {
        return new InvoiceInput(LocalDate.now(), "1.00", issuer, null, null, "Luz", Set.of("6241"), text, file, action);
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
        mvc.perform(multipart("/api/invoices").file(fields(input)).file(file))
                .andExpect(status().isCreated());
        long id = service.list(0, false).items().getFirst().id();
        service.edit(id, entry("Novo", InvoiceInput.FileAction.KEEP, null, InvoiceInput.Action.SAVE), null);
        assertArrayEquals(buffer.toByteArray(), service.file(id).content());
        assertEquals("Novo", service.details(id).issuer());
        assertNull(service.details(id).extractText());
    }

    @Test
    void uploadAllowsMissingTextAndReplacesAtomically() throws Exception {
        var file = new Document("original.pdf", "application/pdf", new byte[]{1, 2});
        long id = service.create(entry("Loja", null, null), file);
        var replacement = entry("Changed", InvoiceInput.FileAction.REPLACE, null, InvoiceInput.Action.SAVE);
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
        long id = service.create(entry("Loja", null, "Text"), file);
        long other = service.create(entry("Loja", null, null), null);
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
