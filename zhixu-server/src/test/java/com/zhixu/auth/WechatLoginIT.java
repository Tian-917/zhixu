package com.zhixu.auth;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.zhixu.parser.DraftService;
import com.zhixu.practice.GradingService;
import com.zhixu.overview.OverviewService;
import com.zhixu.overview.StatisticsService;
import com.zhixu.parser.TextDraftCleanup;
import org.springframework.transaction.support.TransactionTemplate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

@Import(WechatStub.class)
@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1", "zhixu.files.root=target/upload-it", "zhixu.parser.poll=PT1H"})
@ExtendWith(OutputCaptureExtension.class)
class WechatLoginIT {
    @Autowired WechatStub stub;
    @Autowired JdbcTemplate jdbc;
    @Value("${local.server.port}") int port;
    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper json = JsonMapper.builder().build();

    @AfterEach
    void cleanup() {
        stub.now = null;
        jdbc.update("UPDATE paper SET current_version_id=NULL WHERE user_id IN (SELECT id FROM app_user WHERE appid IN (?,?))",
                stub.app, stub.app + "-other");
        jdbc.update("DELETE FROM deletion_object WHERE request_id IN (SELECT d.id FROM deletion_request d JOIN "
                + "app_user u ON u.id=d.user_id WHERE u.appid=?)", stub.app);
        for (String table : List.of("deletion_request", "idempotency_record", "import_draft", "parse_job", "stored_file", "todo", "todo_series", "exam", "schedule",
                "wrong_occurrence", "wrong_item", "grade", "submission", "answer", "practice_item", "practice",
                "question_option", "question_version", "paper_version",
                "paper", "course", "lesson_slot", "semester", "auth_session")) {
            jdbc.update("DELETE FROM " + table + " WHERE user_id IN (SELECT id FROM app_user WHERE appid IN (?,?))",
                    stub.app, stub.app + "-other");
        }
        jdbc.update("DELETE FROM app_user WHERE appid IN (?,?)", stub.app, stub.app + "-other");
    }

    private HttpResponse<String> request(String method, String path, String token, String body, String etag)
            throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1" + path))
                .timeout(Duration.ofSeconds(10)).header("X-User-Id", "101").header("X-Test-User", "101");
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (etag != null) {
            builder.header(method.equals("POST") ? "Idempotency-Key" : "If-Match", etag);
        }
        if (body != null) {
            builder.header("Content-Type", "application/json");
        }
        return http.send(builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        return request("GET", path, token, null, null);
    }

    private HttpResponse<String> exchange(String code) throws Exception {
        return request("POST", "/auth/wechat", null, "{\"code\":\"" + code + "\"}", null);
    }

    private JsonNode login(String openId) throws Exception {
        var response = exchange(stub.code(openId));
        assertEquals(200, response.statusCode());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
        assertFalse(response.body().contains("marker"));
        var body = json.readTree(response.body());
        assertEquals(3, body.size());
        assertEquals(2, body.get("user").size());
        assertTrue(body.get("user").get("id").isString());
        assertTrue(body.get("accessToken").asString().matches("[A-Za-z0-9_-]{43}"));
        assertTrue(Instant.parse(body.get("expiresAt").asString()).isAfter(Instant.now()));
        return body;
    }

    private String token(String openId) throws Exception {
        return login(openId).get("accessToken").asString();
    }

    private JsonNode error(HttpResponse<String> response, int status, String code) {
        assertEquals(status, response.statusCode());
        var body = json.readTree(response.body());
        assertEquals(3, body.size());
        assertEquals(response.headers().firstValue("X-Request-Id").orElseThrow(), body.get("requestId").asString());
        assertEquals(code, body.get("code").asString());
        assertFalse(response.body().contains("marker"));
        assertTrue(response.headers().firstValue("ETag").isEmpty());
        return body.get("message");
    }

    private int count(String sql) {
        return jdbc.queryForObject(sql, Integer.class, stub.app);
    }

    @Test
    @EnabledIfSystemProperty(named = "zhixu.clientIT", matches = "true")
    void compiledMiniProgramRestoresRenewsAndIsolatesTimetables() throws Exception {
        var builder = new ProcessBuilder("node", "../zhixu-miniapp/tests/http.cjs", Integer.toString(port));
        builder.redirectError(ProcessBuilder.Redirect.INHERIT);
        builder.environment().keySet().removeIf(name -> name.startsWith("ZHIXU_"));
        var client = builder.start();
        var scheduler = Executors.newSingleThreadScheduledExecutor();
        scheduler.scheduleWithFixedDelay(parser::runOnce, 0, 250, TimeUnit.MILLISECONDS);
        try {
            try (var input = client.getOutputStream()) {
                var codes = String.join("\n", stub.code("client-a"), stub.code("client-a"), stub.code("client-b"));
                input.write(codes.getBytes(StandardCharsets.UTF_8));
            }
            assertTrue(client.waitFor(60, TimeUnit.SECONDS), "Client timed out");
            assertEquals(0, client.exitValue(), "Client HTTP assertions failed");
            assertEquals(2, count("SELECT COUNT(*) FROM app_user WHERE appid=?"));
        } finally {
            client.destroyForcibly();
            scheduler.shutdownNow();
            assertTrue(scheduler.awaitTermination(5, TimeUnit.SECONDS));
            files.sweep();
        }
    }

    private JsonNode nextExams(String token) throws Exception {
        var response = get("/exams/next", token);
        assertEquals(200, response.statusCode(), response.body());
        return json.readTree(response.body());
    }

    @Autowired com.zhixu.file.ParseWorker parser;
    @Autowired com.zhixu.file.FileCleanup files;
    @Autowired com.zhixu.file.PrivateStorage storage;

    private HttpResponse<String> upload(String token, String course, String name, byte[] data, String key)
            throws Exception {
        String boundary = "zhixu-upload-boundary";
        var form = new java.io.ByteArrayOutputStream();
        form.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"courseId\"\r\n\r\n" + course
                + "\r\n--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + name
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        form.write(data);
        form.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/files"))
                .timeout(Duration.ofSeconds(20)).header("Idempotency-Key", key)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary);
        if (token != null) builder.header("Authorization", "Bearer " + token);
        return http.send(builder.POST(HttpRequest.BodyPublishers.ofByteArray(form.toByteArray())).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private byte[] sample(String name) throws Exception {
        return java.nio.file.Files.readAllBytes(java.nio.file.Path.of("../experiments/exam-parser/samples", name));
    }

    @Test
    void privateUploadOwnershipReplayAndDeletion(CapturedOutput output) throws Exception {
        var a = token("files-a");
        var b = token("files-b");
        var course = examCourse(a);
        var data = sample("standard.pdf");
        var key = "private-file-owner-01";
        error(upload(null, course, "standard.pdf", data, key), 401, "UNAUTHENTICATED");
        error(upload(b, course, "standard.pdf", data, key), 404, "NOT_FOUND");
        var first = upload(a, course, "standard.pdf", data, key);
        assertEquals(202, first.statusCode(), first.body());
        var accepted = json.readTree(first.body());
        var id = accepted.at("/file/id").asString();
        String path = "/files/" + id;
        assertEquals("READY", accepted.at("/file/status").asString());
        assertEquals("QUEUED", accepted.at("/job/status").asString());
        assertEquals(accepted, json.readTree(get("/files/current", a).body()));
        assertEquals(204, get("/files/current", b).statusCode());
        assertEquals(200, upload(a, course, "standard.pdf", data, key).statusCode());
        error(upload(a, course, "standard.pdf", sample("scan.pdf"), key), 409, "IDEMPOTENCY_CONFLICT");
        error(upload(a, course, "second.pdf", data, key + "2"), 429, "UPLOAD_QUOTA");
        error(get(path, b), 404, "NOT_FOUND");
        error(get(path + "/content", b), 404, "NOT_FOUND");
        error(get(path + "/content", null), 401, "UNAUTHENTICATED");
        error(request("DELETE", path, b, null, null), 404, "NOT_FOUND");
        var raw = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1"
                        + path + "/content")).header("Authorization", "Bearer " + a).build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, raw.statusCode());
        assertTrue(MessageDigest.isEqual(data, raw.body()));
        assertEquals("private, no-store", raw.headers().firstValue("Cache-Control").orElseThrow());
        var object = jdbc.queryForObject("SELECT object_key FROM stored_file WHERE id=?", String.class, id);
        assertFalse(first.body().contains(object));
        assertEquals(204, request("DELETE", path, a, null, null).statusCode());
        assertEquals(204, request("DELETE", path, a, null, null).statusCode());
        assertThrows(java.io.IOException.class, () -> storage.open(java.util.UUID.fromString(object)));
        error(get(path + "/content", a), 410, "RESOURCE_GONE");
        error(upload(a, course, "standard.pdf", data, key), 410, "RESOURCE_GONE");
        assertEquals("CANCELLED", jdbc.queryForObject("SELECT status FROM parse_job WHERE file_id=?", String.class, id));
        assertFalse(output.getAll().contains("standard.pdf"));
        assertFalse(output.getAll().contains("%PDF-"));
    }

    @Test
    void concurrentFilesShareOneSlotAndDailyWindow() throws Exception {
        var a = token("quota");
        var course = examCourse(a);
        var data = sample("standard.pdf");
        var pool = Executors.newFixedThreadPool(2);
        var barrier = new CyclicBarrier(2);
        var results = new ArrayList<Future<HttpResponse<String>>>();
        try {
            for (var key : List.of("quota-concurrent-1", "quota-concurrent-2")) {
                results.add(pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    return upload(a, course, "file.pdf", data, key);
                }));
            }
            var statuses = new HashSet<Integer>();
            for (var result : results) statuses.add(result.get(25, TimeUnit.SECONDS).statusCode());
            assertEquals(java.util.Set.of(202, 429), statuses);
        } finally {
            pool.shutdownNow();
        }
        var id = json.readTree(get("/files/current", a).body()).at("/file/id").asString();
        assertEquals(204, request("DELETE", "/files/" + id, a, null, null).statusCode());
        for (int i = 0; i < 19; i++) {
            jdbc.update("""
                    INSERT INTO stored_file(user_id,object_key,original_name,media_type,expires_at,status)
                    SELECT user_id,UUID(),'removed','PDF',UTC_TIMESTAMP(6),'PURGED' FROM stored_file WHERE id=?
                    """, id);
        }
        error(upload(a, course, "file.pdf", data, "quota-daily-limit"), 429, "UPLOAD_QUOTA");
        jdbc.update("UPDATE stored_file SET created_at=UTC_TIMESTAMP(6)-INTERVAL 25 HOUR WHERE id=?", id);
        var next = upload(a, course, "file.pdf", data, "quota-daily-limit");
        assertEquals(202, next.statusCode());
        assertEquals(204, request("DELETE", "/files/" + json.readTree(next.body()).at("/file/id").asString(),
                a, null, null).statusCode());
    }

    @Test
    void rejectsBadFilesAndCompensatesWithoutLogging(CapturedOutput output) throws Exception {
        var a = token("files-invalid");
        var course = examCourse(a);
        String key = "private-reject-test-";
        var bad = "%PDF-1.7 private-body-marker".getBytes(StandardCharsets.UTF_8);
        error(upload(a, course, "marker.pdf", bad, key + 1), 422, "INVALID_FILE");
        error(upload(a, course, "fake.pdf", sample("standard.docx"), key + 2), 415, "FILE_TYPE");
        error(upload(a, course, "bad.doc", bad, key + 3), 415, "FILE_TYPE");
        error(upload(a, course, "empty.pdf", new byte[0], key + 4), 422, "INVALID_FILE");
        error(upload(a, course, "big.pdf", new byte[(5 << 20) + 1], key + 5), 413, "FILE_TOO_LARGE");
        var encrypted = sample("standard.docx");
        encrypted[6] |= 1;
        error(upload(a, course, "locked.docx", encrypted, key + 6), 422, "ENCRYPTED_FILE");
        assertEquals(3, jdbc.queryForObject("""
                SELECT COUNT(*) FROM stored_file f JOIN app_user u ON u.id=f.user_id WHERE appid=?
                AND f.status='PURGED' AND purge_attempts=1 AND purged_at IS NOT NULL
                """, Integer.class, stub.app));
        assertEquals(0, count("SELECT COUNT(*) FROM parse_job j JOIN app_user u ON u.id=j.user_id WHERE appid=?"));
        assertFalse(output.getAll().contains("private-body-marker"));
    }

    @Test
    void reclaimsExpiredAndInterruptedFilesAndRetriesFailedDelete() throws Exception {
        var a = token("files-expiry");
        var course = examCourse(a);
        var response = upload(a, course, "standard.docx", sample("standard.docx"), "private-docx-expiry");
        assertEquals(202, response.statusCode(), response.body());
        var id = json.readTree(response.body()).at("/file/id").asString();
        jdbc.update("UPDATE stored_file SET expires_at=UTC_TIMESTAMP(6) WHERE id=?", id);
        error(get("/files/" + id, a), 410, "RESOURCE_GONE");
        files.sweep();
        assertEquals("EXPIRED", jdbc.queryForObject("SELECT purge_reason FROM stored_file WHERE id=?", String.class, id));
        var key = java.util.UUID.randomUUID();
        jdbc.update("""
                INSERT INTO stored_file(user_id,object_key,original_name,media_type,expires_at)
                SELECT user_id,?,'interrupted.pdf','PDF',UTC_TIMESTAMP(6) FROM stored_file WHERE id=?
                """, key.toString(), id);
        var object = java.nio.file.Path.of("target/upload-it", key.toString());
        java.nio.file.Files.createDirectory(object);
        var blocker = java.nio.file.Files.createFile(object.resolve("block-delete"));
        files.sweep();
        assertEquals("PURGE_PENDING", jdbc.queryForObject("""
                SELECT status FROM stored_file WHERE object_key=? AND purge_reason='INTERRUPTED'
                AND purge_attempts=1 AND retry_at IS NOT NULL
                """, String.class, key.toString()));
        java.nio.file.Files.delete(blocker);
        jdbc.update("UPDATE stored_file SET retry_at=UTC_TIMESTAMP(6) WHERE object_key=?", key.toString());
        files.sweep();
        assertFalse(java.nio.file.Files.exists(object));
        assertEquals("PURGED", jdbc.queryForObject("""
                SELECT status FROM stored_file WHERE object_key=? AND purge_attempts=2
                """, String.class, key.toString()));
    }

    @Test
    void expiredLeaseRecoversOnceAndRunningDeletionFencesWrites() throws Exception {
        var a = token("recover-job");
        var b = token("other-job");
        var course = examCourse(a);
        var result = json.readTree(upload(a, course, "standard.pdf", sample("standard.pdf"), "recovery-test-0001").body());
        var job = result.at("/job/id").asString();
        var path = "/parse-jobs/" + job;
        error(get(path, b), 404, "NOT_FOUND");
        error(request("POST", path + "/cancel", b, null, null), 404, "NOT_FOUND");
        jdbc.update("""
                UPDATE parse_job SET status='RUNNING',attempt=1,lease_token=UUID_TO_BIN(UUID()),
                    lease_until=UTC_TIMESTAMP(6)-INTERVAL 1 SECOND WHERE id=?
                """, job);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(parser::runOnce);
            var second = pool.submit(parser::runOnce);
            first.get(20, TimeUnit.SECONDS);
            second.get(20, TimeUnit.SECONDS);
            var review = json.readTree(get(path, a).body());
            assertEquals("REVIEW", review.path("status").asString(), review.toString());
            assertEquals(2, review.path("attempt").intValue());
            var draft = "/drafts/" + review.path("draftId").asString();
            assertEquals(job, json.readTree(get("/parse-jobs?status=REVIEW", a).body()).at("/items/0/id").asString());
            error(get(draft, b), 404, "NOT_FOUND");
            assertEquals(200, request("PATCH", draft, a, "{\"title\":\"修改保留\"}", "\"1\"").statusCode());
            jdbc.update("UPDATE parse_job SET status='QUEUED',available_at=UTC_TIMESTAMP(6) WHERE id=?", job);
            parser.runOnce();
            assertEquals(review.path("draftId"), json.readTree(get(path, a).body()).path("draftId"));
            assertEquals("修改保留", json.readTree(get(draft, a).body()).path("title").asString());
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM import_draft WHERE parse_job_id=?", Integer.class, job));
            for (int i = 0; i < 2; i++)
                assertEquals(200, request("POST", path + "/cancel", a, null, null).statusCode());
            error(get(draft, a), 410, "RESOURCE_GONE");
            files.sweep();

            var next = json.readTree(upload(a, course, "standard.docx", sample("standard.docx"), "recovery-test-0002").body());
            String running = next.at("/job/id").asString();
            var processing = pool.submit(parser::runOnce);
            waitRunning(running);
            assertEquals(204, request("DELETE", "/files/" + next.at("/file/id").asString(), a, null, null).statusCode());
            processing.get(5, TimeUnit.SECONDS);
            assertEquals("CANCELLED", jdbc.queryForObject("SELECT status FROM parse_job WHERE id=?", String.class, running));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM import_draft WHERE parse_job_id=?", Integer.class, running));
        } finally {
            pool.shutdownNow();
        }
    }

    private void waitRunning(String id) throws Exception {
        for (int i = 0; i < 200; i++) {
            if ("RUNNING".equals(jdbc.queryForObject("SELECT status FROM parse_job WHERE id=?", String.class, id))) return;
            Thread.sleep(10);
        }
        fail("Worker did not claim the job");
    }

    @Test
    void failedJobRetryIsBoundedAndReplaySafe() throws Exception {
        var a = token("retry-job");
        var course = examCourse(a);
        var data = json.readTree(upload(a, course, "scan.pdf", sample("scan.pdf"), "retry-parse-test-01").body());
        var id = data.at("/job/id").asString();
        String path = "/parse-jobs/" + id;
        parser.runOnce();
        assertEquals("SCAN_UNSUPPORTED", json.readTree(get(path, a).body()).at("/failure/code").asString());
        error(request("POST", path + "/retry", a, null, "retry-parse-test-02"), 409, "PARSE_CONFLICT");
        jdbc.update("UPDATE parse_job SET failure_code='TIMEOUT',attempt=2 WHERE id=?", id);
        for (int i = 0; i < 2; i++)
            assertEquals(200, request("POST", path + "/retry", a, null, "retry-parse-test-03").statusCode());
        jdbc.update("""
                UPDATE parse_job SET status='RUNNING',attempt=3,lease_token=UUID_TO_BIN(UUID()),
                    lease_until=UTC_TIMESTAMP(6)-INTERVAL 1 SECOND WHERE id=?
                """, id);
        parser.runOnce();
        var failed = json.readTree(get(path, a).body());
        assertEquals("FAILED", failed.path("status").asString());
        assertFalse(failed.at("/failure/retryable").asBoolean());
        error(request("POST", path + "/retry", a, null, "retry-parse-test-04"), 409, "PARSE_CONFLICT");
        assertEquals(204, request("DELETE", "/files/" + data.at("/file/id").asString(), a, null, null).statusCode());
    }

    private String examCourse(String token) throws Exception {
        var owner = json.readTree(get("/me", token).body()).get("id").asString();
        jdbc.update("""
                INSERT INTO semester(user_id,name,first_monday,total_weeks,is_current)
                VALUES (?,'秋季','2027-09-06',18,1)
                """, owner);
        jdbc.update("""
                INSERT INTO course(user_id,semester_id,name)
                SELECT user_id,id,'高数' FROM semester WHERE current_owner=?
                """, owner);
        return jdbc.queryForObject("SELECT id FROM course WHERE user_id=?", String.class, owner);
    }

    private int selects() {
        return jdbc.queryForObject("SHOW SESSION STATUS LIKE 'Com_select'", (r, i) -> r.getInt(2));
    }

    @Test
    void overviewQueryCountAndShanghaiRollover(@Autowired TransactionTemplate transactions,
            @Autowired OverviewService overview, @Autowired StatisticsService statistics) throws Exception {
        var token = token("overview-21");
        var empty = checked(get("/home", token), 200);
        assertTrue(empty.get("semesterId").isNull());
        assertTrue(empty.get("todos").isEmpty());
        assertTrue(empty.get("paperProgress").isEmpty());
        var course = examCourse(token);
        long owner = jdbc.queryForObject("SELECT user_id FROM course WHERE id=?", Long.class, course);
        long term = jdbc.queryForObject("SELECT semester_id FROM course WHERE id=?", Long.class, course);
        jdbc.update("INSERT INTO lesson_slot VALUES (?,?,1,'08:00','08:45')", owner, term);
        jdbc.update("""
                INSERT INTO schedule(user_id,semester_id,course_id,weekday,start_slot,end_slot,start_week,end_week,week_pattern)
                VALUES (?,?,?,1,1,1,1,18,'ALL')
                """, owner, term, course);
        jdbc.update("INSERT INTO todo(user_id,course_id,title,due_at) VALUES (?,?,'高数','2027-09-06 15:59:59')",
                owner, course);
        stub.now = Instant.parse("2027-09-06T15:59:59Z");
        var home = checked(get("/home", token), 200);
        assertEquals("2027-09-06", home.get("today").asString());
        assertEquals(course, home.at("/lessons/0/courseId").asString());
        assertFalse(home.at("/todos/0/overdue").asBoolean());
        stub.now = stub.now.plusSeconds(1);
        home = checked(get("/home", token), 200);
        assertEquals("2027-09-07", home.get("today").asString());
        assertTrue(home.get("lessons").isEmpty());
        assertTrue(home.at("/todos/0/overdue").asBoolean());

        transactions.executeWithoutResult(tx -> {
            for (int size : List.of(1, 51)) {
                if (size > 1) jdbc.update("""
                        INSERT INTO course(user_id,semester_id,name)
                        WITH RECURSIVE seq AS (SELECT 1 n UNION ALL SELECT n+1 FROM seq WHERE n<50)
                        SELECT ?,?,CONCAT('课',n) FROM seq
                        """, owner, term);
                if (size > 1) jdbc.update("""
                        INSERT INTO schedule(user_id,semester_id,course_id,weekday,start_slot,end_slot,start_week,end_week,week_pattern)
                        SELECT user_id,semester_id,id,2,1,1,1,18,'ALL' FROM course WHERE user_id=? AND id<>?
                        """, owner, course);
                int a = selects();
                assertEquals(size-1, overview.home(owner).lessons().size());
                int b = selects();
                statistics.read(owner, null, null, null, null);
                int c = selects();
                overview.course(owner, Long.parseLong(course), null);
                int d = selects();
                System.out.printf("Step21 courses=%d home=%d statistics=%d course=%d%n", size, b-a, c-b, d-c);
                assertEquals(9, b-a);
                assertEquals(2, c-b);
                assertEquals(11, d-c);
            }
        });
        jdbc.update("UPDATE course SET archived_at=UTC_TIMESTAMP() WHERE id=?", course);
        assertTrue(checked(get("/home", token), 200).get("todos").isEmpty());
        var summary = checked(get("/courses/" + course + "/summary", token), 200);
        assertEquals(1, summary.get("todos").size());
        assertEquals(1, summary.get("schedules").size());
    }

    @Test
    void nextExamAtShanghaiYearBoundaryAndAdjacentSlots() throws Exception {
        String token = token("exam-clock");
        assertTrue(nextExams(token).get("upcomingExam").isNull());
        assertTrue(nextExams(token).get("ongoingExams").isEmpty());
        stub.now = Instant.parse("2027-12-31T15:59:59.999999Z");
        String body = """
                {"courseId":"%s","title":"期末","startsAt":"2028-01-01T01:00:00Z","endsAt":"2028-01-01T03:00:00Z"}
                """.formatted(examCourse(token));
        var key = "exam-clock-first";
        var first = request("POST", "/exams", token, body, key);
        assertEquals(201, first.statusCode(), first.body());
        var path = "/exams/" + json.readTree(first.body()).get("id").asString();
        assertEquals(200, request("POST", "/exams", token, body, key).statusCode());
        var second = body.replace("03:00", "04:00").replace("01:00", "03:00").replace("期末", "实验");
        error(request("POST", "/exams", token, second, key), 409, "IDEMPOTENCY_CONFLICT");
        assertEquals(201, request("POST", "/exams", token, second, "exam-clock-second").statusCode());
        assertEquals(1, nextExams(token).get("upcomingExam").get("remainingDays").intValue());
        stub.now = Instant.parse("2027-12-31T16:00:00Z");
        assertEquals(0, nextExams(token).get("upcomingExam").get("remainingDays").intValue());
        stub.now = Instant.parse("2028-01-01T00:59:59Z");
        assertEquals("期末", nextExams(token).get("upcomingExam").get("title").asString());
        stub.now = Instant.parse("2028-01-01T01:00:00Z");
        var next = nextExams(token);
        assertEquals("实验", next.get("upcomingExam").get("title").asString());
        assertEquals("期末", next.get("ongoingExams").get(0).get("title").asString());
        stub.now = Instant.parse("2028-01-01T03:00:00Z");
        next = nextExams(token);
        assertTrue(next.get("upcomingExam").isNull());
        assertEquals(1, next.get("ongoingExams").size());
        assertEquals("实验", next.get("ongoingExams").get(0).get("title").asString());
        assertEquals("ENDED", json.readTree(get(path, token).body()).get("status").asString());
        stub.now = Instant.parse("2028-01-01T04:00:00Z");
        assertTrue(nextExams(token).get("ongoingExams").isEmpty());
        assertTrue(nextExams(token).get("upcomingExam").isNull());
        assertEquals(2, json.readTree(get("/exams?status=ENDED", token).body()).get("items").size());
        assertEquals(204, request("DELETE", path, token, null, "\"1\"").statusCode());
        error(request("POST", "/exams", token, body, key), 410, "RESOURCE_GONE");
    }

    @Test
    void simultaneousExamsRequireConfirmationOnlyWithinOneAccount() throws Exception {
        var token = token("exam-race");
        var body = """
                {"courseId":"%s","title":"期末","startsAt":"2027-12-31T16:00:00Z","endsAt":"2027-12-31T17:00:00Z"}
                """;
        var input = body.formatted(examCourse(token));
        var pool = Executors.newFixedThreadPool(2);
        var barrier = new CyclicBarrier(2);
        var results = new ArrayList<Future<HttpResponse<String>>>();
        try {
            for (var key : List.of("exam-concurrent-a", "exam-concurrent-b")) {
                results.add(pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    return request("POST", "/exams", token, input, key);
                }));
            }
            var statuses = new HashSet<Integer>();
            for (var result : results) {
                var r = result.get(15, TimeUnit.SECONDS);
                statuses.add(r.statusCode());
                if (r.statusCode() == 409) {
                    assertEquals("EXAM_OVERLAP", json.readTree(r.body()).get("code").asString());
                    assertTrue(r.body().contains("2028-01-01 00:00"));
                }
            }
            assertEquals(java.util.Set.of(201, 409), statuses);
        } finally {
            pool.shutdownNow();
        }
        String other = token("exam-other");
        var theirs = request("POST", "/exams", other, body.formatted(examCourse(other)), "exam-concurrent-a");
        assertEquals(201, theirs.statusCode(), theirs.body());
        assertFalse(json.readTree(theirs.body()).get("overlaps").booleanValue());
        assertEquals(1, json.readTree(get("/exams?month=2028-01", token).body()).get("items").size());
        assertTrue(json.readTree(get("/exams?month=2027-12", token).body()).get("items").isEmpty());
    }

    private JsonNode todos(String token, String view) throws Exception {
        var response = get("/todos?view=" + view, token);
        assertEquals(200, response.statusCode(), response.body());
        return json.readTree(response.body()).get("items");
    }

    @Test
    void midnightEqualityReplayAndUndo() throws Exception {
        var token = token("todo-clock");
        stub.now = Instant.parse("2027-03-01T15:59:59Z");
        String input = """
                {"title":"复习","dueAt":"2027-03-01T16:00:00Z"}
                """;
        var first = request("POST", "/todos", token, input, "todo-midnight-001");
        assertEquals(201, first.statusCode(), first.body());
        var path = "/todos/" + json.readTree(first.body()).get("id").asString();
        assertEquals(200, request("POST", "/todos", token, input, "todo-midnight-001").statusCode());
        error(request("POST", "/todos", token, input.replace("复习", "重做"), "todo-midnight-001"),
                409, "IDEMPOTENCY_CONFLICT");
        assertEquals(1, todos(token, "FUTURE").size());
        assertEquals(0, todos(token, "TODAY").size());
        stub.now = stub.now.plusSeconds(1);
        assertEquals(0, todos(token, "FUTURE").size());
        assertFalse(todos(token, "TODAY").get(0).get("overdue").booleanValue());
        assertEquals(0, todos(token, "OVERDUE").size());
        stub.now = stub.now.plusNanos(1000);
        assertTrue(todos(token, "TODAY").get(0).get("overdue").booleanValue());
        assertEquals(1, todos(token, "OVERDUE").size());
        String done = "{\"completed\":true}";
        String undo = "{\"completed\":false}";
        assertEquals(200, request("PATCH", path, token, done, "\"1\"").statusCode());
        assertFalse(todos(token, "COMPLETED").get(0).get("overdue").booleanValue());
        assertEquals(0, todos(token, "OVERDUE").size());
        assertEquals(0, todos(token, "TODAY").size());
        for (int i = 0; i < 2; i++) assertEquals(200, request("PUT", path, token, undo, "\"2\"").statusCode());
        error(request("PUT", path, token, done, "\"1\""), 412, "VERSION_CONFLICT");
        assertEquals(3, todos(token, "OVERDUE").get(0).get("revision").intValue());
        assertEquals(200, request("PUT", path, token, "{\"dueAt\":null}", "\"3\"").statusCode());
        assertFalse(todos(token, "NO_DEADLINE").get(0).get("overdue").booleanValue());
        assertEquals(0, todos(token, "OVERDUE").size());
    }

    @Test
    void statusRetriesCannotOverwriteAnotherEditAndRemovedRowsStayHidden() throws Exception {
        var token = token("todo-retry");
        stub.now = Instant.parse("2027-03-01T16:00:00Z");
        var body = "{\"title\":\"自测\"}";
        var key = "todo-retry-status";
        var create = request("POST", "/todos", token, body, key);
        assertEquals(201, create.statusCode(), create.body());
        var path = "/todos/" + json.readTree(create.body()).get("id").asString();
        var done = "{\"completed\":true}";
        assertEquals(200, request("PUT", path, token, done, "\"1\"").statusCode());
        error(request("PUT", path, token, done, null), 428, "VERSION_REQUIRED");
        error(request("PUT", path, token, done, "\"9\""), 412, "VERSION_CONFLICT");
        var mixed = "{\"completed\":true,\"title\":\"不能覆盖\"}";
        error(request("PUT", path, token, mixed, "\"1\""), 412, "VERSION_CONFLICT");
        assertEquals("自测", todos(token, "COMPLETED").get(0).get("title").asString());
        assertEquals(204, request("DELETE", path, token, null, "\"2\"").statusCode());
        error(request("POST", "/todos", token, body, key), 410, "RESOURCE_GONE");
        assertEquals(0, todos(token, "ALL").size());
    }

    @Test
    void concurrentCompletionKeepsOneSuccessorAndOriginalAnchor() throws Exception {
        String token = token("weekly");
        stub.now = Instant.parse("2027-03-01T15:58:00Z");
        String body = """
                {"template":{"title":"每周复习","priority":"HIGH"},"firstDate":"2027-03-01","localTime":"23:59"}
                """;
        var created = request("POST", "/todo-series", token, body, "weekly-replay-001");
        assertEquals(201, created.statusCode(), created.body());
        assertEquals(200, request("POST", "/todo-series", token, body, "weekly-replay-001").statusCode());
        var first = todos(token, "TODAY").get(0);
        var path = "/todos/" + first.get("id").asString();
        var anchor = first.get("occurrenceAt").asString();
        String edit = """
                {"title":"仅此一次","dueAt":"2027-03-02T16:00:00Z"}
                """;
        assertEquals(200, request("PUT", path, token, edit, "\"1\"").statusCode());
        String done = "{\"completed\":true}";
        var pool = Executors.newFixedThreadPool(6);
        var start = new CyclicBarrier(6);
        var results = new ArrayList<Future<HttpResponse<String>>>();
        try {
            for (int i = 0; i < 6; i++) results.add(pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return request("PATCH", path, token, done, "\"2\"");
            }));
            for (var response : results) {
                var r = response.get(15, TimeUnit.SECONDS);
                assertEquals(200, r.statusCode(), r.body());
                assertEquals(3, json.readTree(r.body()).get("revision").intValue());
            }
        } finally {
            pool.shutdownNow();
        }
        var rows = todos(token, "ALL");
        assertEquals(2, rows.size());
        assertEquals("每周复习", rows.get(0).get("title").asString());
        assertEquals("2027-03-08T15:59:00Z", rows.get(0).get("dueAt").asString());
        assertEquals(anchor, rows.get(1).get("occurrenceAt").asString());
        assertEquals(200, request("PUT", path, token, "{\"completed\":false}", "\"3\"").statusCode());
        assertEquals(200, request("PUT", path, token, done, "\"4\"").statusCode());
        assertEquals(2, todos(token, "ALL").size());
        assertEquals(rows.get(0), todos(token, "ACTIVE").get(0));
        stub.now = Instant.parse("2027-03-15T16:00:00Z");
        assertEquals(2, todos(token, "OVERDUE").size());
        assertEquals(3, todos(token, "ALL").size());
    }

    @Test
    void concurrentFirstLoginCreatesOneUserAndDistinctSessions() throws Exception {
        int n = 8;
        var pool = Executors.newFixedThreadPool(n);
        var start = new CyclicBarrier(n);
        var requests = new ArrayList<Future<JsonNode>>();
        try {
            for (int i = 0; i < n; i++) {
                requests.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return login("same-marker");
                }));
            }
            var ids = new HashSet<String>();
            var tokens = new HashSet<String>();
            for (var future : requests) {
                var result = future.get(15, TimeUnit.SECONDS);
                ids.add(result.get("user").get("id").asString());
                tokens.add(result.get("accessToken").asString());
            }
            ids.add(login("same-marker").get("user").get("id").asString());
            assertEquals(1, ids.size());
            assertEquals(n, tokens.size());
            assertEquals(1, count("SELECT COUNT(*) FROM app_user WHERE appid=?"));
            assertEquals(n + 1, count("""
                    SELECT COUNT(*) FROM auth_session s JOIN app_user u ON s.user_id=u.id
                    WHERE u.appid=? AND TIMESTAMPDIFF(SECOND,s.created_at,s.expires_at)=604800
                    """));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void rejectedCodeTimeoutAndMalformedUpstreamNeverIssueSessions(CapturedOutput output) throws Exception {
        error(exchange("invalid-marker"), 401, "UNAUTHENTICATED");
        error(exchange(stub.prepare("{\"errcode\":40226}")), 401, "UNAUTHENTICATED");
        error(exchange(stub.prepare("{\"errcode\":45011}")), 429, "RATE_LIMITED");
        for (String reply : List.of("not-json-marker", "redirect", "null", "{\"errcode\":-1}",
                "{\"openid\":\"marker\"}", "{\"errcode\":\"0\",\"openid\":\"marker\",\"session_key\":\"marker\"}")) {
            error(exchange(stub.prepare(reply)), 503, "WECHAT_UNAVAILABLE");
        }
        assertTimeout(Duration.ofSeconds(5), () -> {
            error(exchange(stub.prepare("stall")), 503, "WECHAT_UNAVAILABLE");
        });
        assertEquals(0, count("SELECT COUNT(*) FROM app_user WHERE appid=?"));
        assertFalse(output.getAll().contains("marker"));
    }

    @Test
    void rejectsIdentityInjectionAndReplay() throws Exception {
        for (String body : List.of("{\"code\":1}", "{\"code\":\" \"}", "{\"code\":\"" + "x".repeat(257) + "\"}",
                "{\"code\":\"marker\",\"openid\":\"101\"}", "{\"userId\":101}")) {
            error(request("POST", "/auth/wechat", null, body, null), 400, "VALIDATION_ERROR");
        }
        error(get("/me?userId=101", null), 401, "UNAUTHENTICATED");
        error(get("/me", "x".repeat(43)), 401, "UNAUTHENTICATED");
        error(get("/courses/101", "malformed"), 401, "UNAUTHENTICATED");
        String code = stub.code("once-marker");
        assertEquals(200, exchange(code).statusCode());
        error(exchange(code), 401, "UNAUTHENTICATED");
        assertEquals(1, count("SELECT COUNT(*) FROM auth_session s JOIN app_user u ON u.id=s.user_id WHERE u.appid=?"));
    }

    @Test
    void logoutRevokesOnlyPresentedDigestAndExpiryIsEnforced(CapturedOutput output) throws Exception {
        var result = login("owner-marker");
        var user = result.get("user");
        assertTrue(user.get("currentSemesterId").isNull());
        String first = result.get("accessToken").asString();
        String second = token("owner-marker");
        assertEquals(user, json.readTree(get("/me", first).body()));
        var logout = request("POST", "/auth/logout", first, null, null);
        assertEquals(204, logout.statusCode());
        assertTrue(logout.body().isEmpty());
        error(get("/me", first), 401, "UNAUTHENTICATED");
        error(request("POST", "/auth/logout", first, null, null), 401, "UNAUTHENTICATED");
        error(request("PATCH", "/courses/1", first, "{}", null), 401, "UNAUTHENTICATED");
        assertEquals(200, get("/me", second).statusCode());
        var digest = MessageDigest.getInstance("SHA-256").digest(first.getBytes(StandardCharsets.US_ASCII));
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM auth_session WHERE user_id=? AND revoked_at IS NOT NULL
                AND token_digest=?
                """, Integer.class, user.get("id").asString(), digest));
        jdbc.update("UPDATE auth_session SET expires_at=UTC_TIMESTAMP(6) WHERE user_id=?", user.get("id").asString());
        error(get("/me", second), 401, "UNAUTHENTICATED");
        String logs = output.getAll();
        assertTrue(logs.contains("requestId=" + logout.headers().firstValue("X-Request-Id").orElseThrow()));
        assertFalse(logs.contains("marker") || logs.contains(first) || logs.contains(second));
    }

    @Test
    void sameOpenIdUnderAnotherAppDoesNotShareAccountsOrSessions() throws Exception {
        var other = login("shared-marker");
        jdbc.update("UPDATE app_user SET appid=? WHERE appid=?", stub.app + "-other", stub.app);
        error(get("/me", other.get("accessToken").asString()), 401, "UNAUTHENTICATED");
        var current = login("shared-marker");
        assertNotEquals(other.get("user").get("id"), current.get("user").get("id"));
        assertEquals(200, get("/me", current.get("accessToken").asString()).statusCode());
    }

    @Test
    void closingAccountCannotReuseOrAcquireASession() throws Exception {
        String token = token("closing-marker");
        jdbc.update("UPDATE app_user SET status='CLOSING' WHERE appid=?", stub.app);
        error(get("/me", token), 401, "UNAUTHENTICATED");
        error(exchange(stub.code("closing-marker")), 401, "UNAUTHENTICATED");
        assertEquals(1, count("SELECT COUNT(*) FROM app_user WHERE appid=? AND status='CLOSING'"));
    }

    @Test
    void otherOwnersCourseLooksMissingForReadsAndWrites() throws Exception {
        var a = login("alice-marker");
        String alice = a.get("accessToken").asString();
        String bob = token("bob-marker");
        String owner = a.get("user").get("id").asString();
        jdbc.update("""
                INSERT INTO semester(user_id,name,first_monday,total_weeks,is_current)
                VALUES (?,'春季','2026-03-02',18,1)
                """, owner);
        String semester = jdbc.queryForObject("SELECT id FROM semester WHERE current_owner=?", String.class, owner);
        jdbc.update("INSERT INTO course(user_id,semester_id,name,teacher) VALUES (?,?,'数学','张老师')", owner, semester);
        String id = jdbc.queryForObject("SELECT id FROM course WHERE user_id=?", String.class, owner);
        String path = "/courses/" + id;
        String absent = "/courses/" + Long.MAX_VALUE;
        assertEquals(semester, json.readTree(get("/me", alice).body()).get("currentSemesterId").asString());
        assertTrue(json.readTree(get("/me", bob).body()).get("currentSemesterId").isNull());
        var original = get(path, alice);
        assertEquals(200, original.statusCode());
        assertEquals("\"1\"", original.headers().firstValue("ETag").orElseThrow());
        String forged = "?userId=" + owner;
        assertEquals(error(get(absent + forged, bob), 404, "NOT_FOUND"),
                error(get(path + forged, bob), 404, "NOT_FOUND"));
        String patch = "{\"name\":\"代数\",\"teacher\":null,\"archived\":true}";
        for (String tag : new String[] {null, "\"1\"", "\"999\""}) {
            assertEquals(error(request("PATCH", absent, bob, patch, tag), 404, "NOT_FOUND"),
                    error(request("PATCH", path, bob, patch, tag), 404, "NOT_FOUND"));
        }
        assertEquals(original.body(), get(path, alice).body());
        error(request("PATCH", path, alice, patch, null), 428, "VERSION_REQUIRED");
        error(request("PATCH", path, alice, "{\"userId\":\"101\"}", "\"1\""), 400, "VALIDATION_ERROR");
        var changed = request("PATCH", path, alice, patch, "\"1\"");
        assertEquals(200, changed.statusCode());
        assertEquals("\"2\"", changed.headers().firstValue("ETag").orElseThrow());
        var course = json.readTree(changed.body());
        assertEquals("代数", course.get("name").asString());
        assertTrue(course.get("teacher").isNull());
        Instant.parse(course.get("archivedAt").asString());
        assertEquals(semester, course.get("semesterId").asString());
        error(request("PATCH", path, alice, patch, "\"1\""), 412, "VERSION_CONFLICT");
        error(get(path, bob), 404, "NOT_FOUND");
        var restored = request("PATCH", path, alice, "{\"archived\":false}", "\"2\"");
        assertTrue(json.readTree(restored.body()).get("archivedAt").isNull());
    }

    private HttpResponse<String> publish(String path, String token, int revision) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1" + path + "/publish"))
                .timeout(Duration.ofSeconds(10)).header("Authorization", "Bearer " + token)
                .header("If-Match", "\"" + revision + "\"").header("Idempotency-Key", "publish-test-key-" + revision)
                .POST(HttpRequest.BodyPublishers.noBody()).build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void confirmationRollsBackTogetherAndExpiryRemovesPrivateText(
            @Autowired DraftService drafts, @Autowired TransactionTemplate transactions,
            @Autowired TextDraftCleanup cleanup) throws Exception {
        String token = token("text-rollback");
        String course = examCourse(token);
        long owner = jdbc.queryForObject("SELECT user_id FROM course WHERE id=?", Long.class, course);
        String text = "1. [判断题] 甲\n参考答案\n1. 对";
        String body = json.writeValueAsString(java.util.Map.of("courseId", course, "text", text, "title", "自测"));
        var created = request("POST", "/drafts/text", token, body, "preview-rollback");
        assertEquals(201, created.statusCode(), created.body());
        long id = Long.parseLong(json.readTree(created.body()).get("id").asString());
        transactions.executeWithoutResult(tx -> {
            drafts.confirm(owner, id, "\"1\"");
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM question_version WHERE user_id=?", Integer.class, owner));
            assertEquals("CONFIRMED", jdbc.queryForObject("SELECT status FROM import_draft WHERE id=?", String.class, id));
            tx.setRollbackOnly();
        });
        for (var table : List.of("paper", "paper_version", "question_version"))
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE user_id=?", Integer.class, owner));
        var path = "/drafts/" + id;
        assertEquals(text, json.readTree(get(path, token).body()).get("sourceExcerpt").asString());
        jdbc.update("UPDATE import_draft SET expires_at=UTC_TIMESTAMP(6) WHERE id=?", id);
        error(get(path, token), 410, "RESOURCE_GONE");
        cleanup.purgeExpired();
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM import_draft WHERE id=? AND status='REMOVED' AND paper_id IS NULL
                    AND candidates IS NULL AND source_excerpt IS NULL
                """, Integer.class, id));
    }

    private static final String SAMPLE = """
            {"title":"高等数学·自测卷","questions":[
              {"type":"SINGLE","stem":"函数 f(x)=x² 在 x=2 处的导数是多少？","maxScore":1,
               "options":[{"key":"A","body":"2"},{"key":"B","body":"4"},{"key":"C","body":"8"},{"key":"D","body":"0"}],
               "referenceAnswer":{"optionKeys":["B"]}},
              {"type":"MULTIPLE","stem":"下列哪些函数在实数范围内为偶函数？","maxScore":1,
               "options":[{"key":"A","body":"x²"},{"key":"B","body":"x"},{"key":"C","body":"cos(x)"},{"key":"D","body":"sin(x)"}],
               "referenceAnswer":{"optionKeys":["A","C"]},"explanation":"关于 y 轴对称"},
              {"type":"TRUE_FALSE","stem":"函数在某点可导，则在该点连续。","maxScore":1,"options":[],"referenceAnswer":{"value":true}},
              {"type":"SHORT","stem":"用自己的话解释导数的几何意义。","maxScore":1,"options":[]}]}
            """;

    private HttpResponse<String> privacy(String token, String path, String secret, String body, String tag)
            throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1" + path));
        if (token != null) builder.header("Authorization", "Bearer " + token);
        if (tag != null) builder.header("If-Match", tag).header("X-Deletion-Confirmation", secret).DELETE();
        else builder.header("X-Deletion-Receipt", secret);
        if (body != null) builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void paperDeletionRechecksImpactAndDetachesLinks() throws Exception {
        String a = token("privacy-paper"), b = token("privacy-b");
        String paper = publishSample(a, SAMPLE);
        String path = "/papers/" + paper;
        var stale = checked(get(path + "/deletion-preview", a), 200);
        var run = begin(a, paper, null);
        checked(request("POST", "/practices/" + run.at("/practice/id").asString() + "/submit", a,
                "{\"expectedRevision\":1,\"acceptUnanswered\":true}", "privacy-submission"), 200);
        jdbc.update("""
                INSERT INTO exam(user_id,course_id,review_paper_id,title,starts_at,ends_at)
                SELECT user_id,course_id,id,'期末',NOW(),NOW()+INTERVAL 1 HOUR FROM paper WHERE id=?
                """, paper);
        jdbc.update("""
                INSERT INTO todo(user_id,course_id,wrong_item_id,title,due_at)
                SELECT user_id,course_id,id,'重做',NOW() FROM wrong_item WHERE paper_id=? LIMIT 1
                """, paper);
        jdbc.update("""
                INSERT INTO todo_series(user_id,course_id,paper_id,title,first_due_local)
                SELECT user_id,course_id,id,'复习',NOW() FROM paper WHERE id=?
                """, paper);
        var preview = get(path + "/deletion-preview", a);
        String tag = preview.headers().firstValue("ETag").orElseThrow();
        var data = checked(preview, 200);
        String confirmation = data.get("confirmationToken").asString();
        assertEquals(1, data.get("practiceCount").intValue());
        assertEquals(3, data.get("wrongItemCount").intValue());
        assertEquals(2, data.get("todoLinkCount").intValue());
        assertEquals(1, data.get("examLinkCount").intValue());
        error(get(path + "/deletion-preview", b), 404, "NOT_FOUND");
        error(privacy(b, path, confirmation, null, tag), 404, "NOT_FOUND");
        error(privacy(a, path, stale.get("confirmationToken").asString(), null, tag), 412, "VERSION_CONFLICT");
        error(privacy(a, path, confirmation, null, "\"1\""), 412, "VERSION_CONFLICT");
        var deleted = privacy(a, path, confirmation, null, tag);
        assertEquals(204, deleted.statusCode(), deleted.body());
        assertEquals(204, privacy(a, path, confirmation, null, tag).statusCode());
        error(get(path, a), 404, "NOT_FOUND");
        var summary = checked(get("/me/data-summary", a), 200);
        for (String name : List.of("practiceCount","wrongItemCount","paperCount")) assertEquals(0, summary.get(name).intValue());
        for (String name : List.of("examCount","todoCount","courseCount")) assertEquals(1, summary.get(name).intValue());
        assertEquals(1, count("SELECT COUNT(*) FROM todo_series t JOIN app_user u ON u.id=t.user_id "
                + "WHERE u.appid=? AND paper_id IS NULL AND revision=2"));
        assertEquals(0, checked(get("/me/data-summary", b), 200).get("courseCount").intValue());
    }

    @Test
    void closureIsImmediateAndReceiptSurvivesObjectRetry(@Autowired com.zhixu.privacy.DeletionWorker worker)
            throws Exception {
        String a = token("privacy-close"), other = token("privacy-close"), b = token("privacy-other");
        String paper = publishSample(a, SAMPLE);
        var run = begin(a, paper, null);
        String course = run.at("/practice/courseId").asString();
        var file = checked(upload(a, course, "test.pdf", sample("standard.pdf"), "privacy-original"), 202);
        String id = file.at("/file/id").asString();
        String key = jdbc.queryForObject("SELECT object_key FROM stored_file WHERE id=?", String.class, id);
        var object = java.nio.file.Path.of("target/upload-it", key);
        assertTrue(java.nio.file.Files.size(object) > 0);
        java.nio.file.Files.delete(object);
        java.nio.file.Files.createDirectory(object);
        var blocker = java.nio.file.Files.createFile(object.resolve("block-delete"));
        String ticket = java.util.UUID.randomUUID().toString(), secret = "a".repeat(43);
        String path = "/deletion-receipts/" + ticket;
        String body = "{\"scope\":\"ACCOUNT\",\"receiptId\":\"" + ticket + "\",\"confirm\":true}";
        String url = "/me/deletion-requests";
        error(privacy(a, url, secret, body.replace("true","false"), null), 400, "VALIDATION_ERROR");
        checked(privacy(a, url, secret, body, null), 202);
        for (String old : List.of(a, other)) {
            error(get("/me", old), 401, "UNAUTHENTICATED");
            error(get("/files/" + id + "/content", old), 401, "UNAUTHENTICATED");
        }
        error(get(path, b), 404, "NOT_FOUND");
        error(privacy(b, path, "b".repeat(43), null, null), 404, "NOT_FOUND");
        error(privacy(b, url, secret, body, null), 409, "IDEMPOTENCY_CONFLICT");
        assertEquals(200, get("/me", b).statusCode());
        worker.sweep();
        var failed = checked(privacy(null, path, secret, null, null), 200);
        assertEquals("FAILED", failed.get("status").asString());
        assertEquals(6, failed.size());
        java.nio.file.Files.delete(blocker);
        jdbc.update("UPDATE deletion_request SET retry_at=NULL WHERE request_key=?", ticket);
        worker.sweep();
        assertFalse(java.nio.file.Files.exists(object));
        assertEquals("DONE", checked(privacy(null, path, secret, null, null), 200).get("status").asString());
        for (String table : List.of("auth_session","paper","practice","stored_file","parse_job","course","idempotency_record")) {
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM " + table +
                    " WHERE user_id=(SELECT user_id FROM deletion_request WHERE request_key=?)", Integer.class, ticket));
        }
        String fresh = token("privacy-close");
        error(get("/courses/" + course, fresh), 404, "NOT_FOUND");
        jdbc.update("UPDATE deletion_request SET expires_at=NOW() WHERE request_key=?", ticket);
        worker.sweep();
        error(privacy(null, path, secret, null, null), 404, "NOT_FOUND");
    }

    @Test
    void scopesReplayOnceAndRestoreFromIndependentLedger(@Autowired com.zhixu.privacy.DeletionReplay replay)
            throws Exception {
        String a = token("privacy-scope"), b = token("privacy-survivor");
        String otherCourse = examCourse(b);
        String paper = publishSample(a, SAMPLE);
        String key = java.util.UUID.randomUUID().toString(), secret = "s".repeat(43);
        String url = "/me/deletion-requests";
        String body = "{\"scope\":\"LEARNING\",\"receiptId\":\"" + key + "\",\"confirm\":true}";
        checked(privacy(a, url, secret, body, null), 202);
        error(get("/papers/" + paper, a), 404, "NOT_FOUND");
        var summary = checked(get("/me/data-summary", a), 200);
        assertEquals(1, summary.get("courseCount").intValue());
        String owner = checked(get("/me", a), 200).get("id").asString();
        String sql = "INSERT INTO paper(user_id,course_id,title) SELECT user_id,id,'手录' FROM course WHERE user_id=?";
        jdbc.update(sql, owner);
        checked(privacy(a, url, secret, body, null), 202);
        assertEquals(1, checked(get("/me/data-summary", a), 200).get("paperCount").intValue());
        error(privacy(a, url, secret, body.replace("LEARNING", "ACCOUNT"), null), 409, "IDEMPOTENCY_CONFLICT");
        checked(privacy(a, url, "t".repeat(43), body.replace("LEARNING","ALL_DATA")
                .replace(key, java.util.UUID.randomUUID().toString()), null), 202);
        assertEquals(0, checked(get("/me/data-summary", a), 200).get("courseCount").intValue());
        // Simulate an older snapshot missing the committed ALL_DATA marker and containing its deleted data.
        var ledger = java.nio.file.Files.createTempFile("zhixu-delete", ".tsv");
        String export = java.nio.file.Files.readString(java.nio.file.Path.of("../scripts/export-deletions.sql"));
        var lines = jdbc.query(export.substring(export.indexOf("SELECT")), (r, i) -> String.join("\t",
                r.getString(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5),r.getString(6),r.getString(7)));
        java.nio.file.Files.write(ledger, lines);
        jdbc.update("DELETE FROM deletion_request WHERE user_id=? AND scope='ALL_DATA'", owner);
        examCourse(a);
        jdbc.update(sql, owner);
        replay.replay(ledger, lines.size());
        error(get("/me", a), 401, "UNAUTHENTICATED");
        a = token("privacy-scope");
        assertEquals(0, checked(get("/me/data-summary", a), 200).get("courseCount").intValue());
        String later = examCourse(a);
        replay.replay(ledger, lines.size());
        assertEquals(200, get("/courses/" + later, token("privacy-scope")).statusCode());
        assertEquals(200, get("/courses/" + otherCourse, token("privacy-survivor")).statusCode());
        java.nio.file.Files.delete(ledger);
    }

    @Test
    void everyMappedOperationRequiresItsCredential(@Autowired
            org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping requestMappingHandlerMapping)
            throws Exception {
        var routes = new HashSet<String>();
        for (var mapping : requestMappingHandlerMapping.getHandlerMethods().keySet()) {
            for (String pattern : mapping.getPatternValues()) {
                if (!pattern.startsWith("/api/v1/")) continue;
                String path = pattern.substring(7).replaceAll("\\{[^}]+}", "1");
                for (var verb : mapping.getMethodsCondition().getMethods()) {
                    String method = verb.name();
                    routes.add(method + " " + pattern);
                    if (path.equals("/auth/wechat")) continue;
                    if (path.equals("/files")) {
                        error(upload(null, "1", "test.pdf", new byte[]{1}, "privacy-upload-check"), 401, "UNAUTHENTICATED");
                        continue;
                    }
                    boolean proof = path.startsWith("/deletion-receipts/");
                    var result = request(method, path, null, null, null);
                    assertEquals(proof ? 404 : 401, result.statusCode(), method + " " + path);
                }
            }
        }
        assertEquals(94, routes.size(), "Review new endpoints and extend the A/B matrix");
        System.out.println("Privacy checked HTTP operations: " + routes.size());
    }

    @Test
    void secondAccountCannotReferenceAnyOwnedResource() throws Exception {
        String a = token("matrix-a"), b = token("matrix-b");
        String paper = publishSample(a, SAMPLE);
        String path = "/papers/" + paper;
        var run = begin(a, paper, null);
        String practice = "/practices/" + run.at("/practice/id").asString();
        String course = run.at("/practice/courseId").asString();
        String semester = checked(get("/me", a), 200).get("currentSemesterId").asString();
        String version = checked(get(path, a), 200).get("currentVersionId").asString();
        String owner = checked(get("/me", a), 200).get("id").asString();
        checked(request("POST", practice + "/submit", a, "{\"expectedRevision\":1,\"acceptUnanswered\":true}",
                "privacy-matrix-submit"), 200);
        jdbc.update("INSERT INTO lesson_slot VALUES(?,?,1,'08:00','08:45')", owner, semester);
        jdbc.update("""
                INSERT INTO schedule(user_id,semester_id,course_id,weekday,start_slot,end_slot,start_week,end_week)
                VALUES(?,?,?,1,1,1,1,2)
                """, owner, semester, course);
        String schedule = jdbc.queryForObject("SELECT id FROM schedule WHERE user_id=?", String.class, owner);
        String wrong = jdbc.queryForObject("SELECT MIN(id) FROM wrong_item WHERE user_id=?", String.class, owner);
        String grade = jdbc.queryForObject("SELECT MIN(id) FROM grade WHERE user_id=?", String.class, owner);
        String title = "{\"title\":\"私有试卷\",\"courseId\":\"" + course + "\"";
        String exam = title + ",\"startsAt\":\"2027-04-01T00:00:00Z\",\"endsAt\":\"2027-04-01T01:00:00Z\"}";
        String series = "{\"template\":" + title + "},\"firstDate\":\"2027-04-01\",\"localTime\":\"08:00\"}";
        String text = title + ",\"text\":\"1. [判断题] 甲\"}";
        String seriesPath = "/todo-series/" + checked(request("POST", "/todo-series", a, series,
                "matrix-weekly-rule"), 201).get("id").asString();
        String todo = jdbc.queryForObject("SELECT id FROM todo WHERE user_id=? LIMIT 1", String.class, owner);
        String examPath = "/exams/" + checked(request("POST", "/exams", a, exam, "matrix-owner-exam"), 201).get("id").asString();
        String draft = "/drafts/" + checked(request("POST", "/drafts/text", a, text, "matrix-owner-text"), 201).get("id").asString();
        String job = "/parse-jobs/" + checked(upload(a, course, "test.pdf", sample("standard.pdf"),
                "matrix-owner-file"), 202).at("/job/id").asString();
        String one = "\"1\"";
        for (var url : List.of("/semesters/" + semester, "/courses/" + course, "/schedules/" + schedule,
                "/todos/" + todo, seriesPath, examPath, draft, path, "/wrong-items/" + wrong)) {
            assertEquals(200, get(url, a).statusCode(), url);
            error(get(url, b), 404, "NOT_FOUND");
            String write = url.equals(seriesPath) ? url + "?fromOccurrenceAt=2027-04-01T00:00:00Z" : url;
            for (String verb : List.of("PUT","PATCH","DELETE")) {
                if (verb.equals("DELETE") && url.equals(path)) continue; // confirmation header covered separately
                var response = request(verb, write, b, verb.equals("DELETE") ? null : "{\"title\":\"B\"}", one);
                assertEquals(404, response.statusCode(), verb + " " + write + response.body());
            }
        }
        for (String url : List.of("/timetable?semesterId=" + semester + "&week=1", "/courses?semesterId=" + semester,
                "/courses/" + course + "/summary", "/courses/" + course + "/schedules", "/todos?courseId=" + course,
                "/exams?courseId=" + course, "/papers?courseId=" + course, "/drafts?courseId=" + course,
                job, path + "/draft", path + "/versions", path + "/versions/" + version,
                path + "/deletion-preview", "/practices?paperId=" + paper, practice, practice + "/result",
                "/wrong-items?paperId=" + paper, "/wrong-items/summary?paperId=" + paper,
                "/wrong-items/" + wrong + "/attempts", "/statistics?courseId=" + course, "/statistics?paperId=" + paper)) {
            var response = get(url, b);
            assertEquals(404, response.statusCode(), url + response.body());
        }
        for (String url : List.of("/semesters","/courses","/todos","/exams","/papers","/practices",
                "/wrong-items","/drafts","/parse-jobs")) {
            assertEquals(0, checked(get(url, b), 200).get("items").size(), url);
        }
        for (String url : List.of("/exams/next","/home","/statistics","/wrong-items/summary","/me/data-summary")) {
            assertFalse(checked(get(url, b), 200).toString().contains("私有试卷"));
        }
        for (String verb : List.of("PUT","PATCH")) {
            error(request(verb, "/grades/" + grade, b, "{\"score\":0}", one), 404, "NOT_FOUND");
            error(request(verb, practice + "/position", b, "{\"position\":1}", one), 404, "NOT_FOUND");
        }
        error(answer(b, run, 0, "null"), 404, "NOT_FOUND");
        error(request("PUT", "/me/current-semester", b, "{\"semesterId\":\"" + semester + "\"}", null), 404, "NOT_FOUND");
        error(request("PUT", path + "/draft", b, SAMPLE, one), 404, "NOT_FOUND");
        error(request("POST", draft + "/confirm", b, null, null), 404, "NOT_FOUND");
        error(publish(path, b, 3), 404, "NOT_FOUND");
        var bodies = java.util.Map.ofEntries(
                java.util.Map.entry("/courses", "{\"name\":\"B\",\"semesterId\":\"" + semester + "\"}"),
                java.util.Map.entry("/courses/" + course + "/schedules",
                        "{\"weekday\":1,\"startSlot\":1,\"endSlot\":1,\"startWeek\":1,\"endWeek\":2,\"weekPattern\":\"ALL\"}"),
                java.util.Map.entry("/todos", title + "}"), java.util.Map.entry("/todo-series", series),
                java.util.Map.entry("/exams", exam), java.util.Map.entry("/papers", title + "}"),
                java.util.Map.entry("/drafts/text", text),
                java.util.Map.entry(path + "/copy", "{\"title\":\"B\",\"versionId\":\"" + version + "\"}"),
                java.util.Map.entry("/practices", "{\"paperId\":\"" + paper + "\",\"mode\":\"ORDERED\"}"),
                java.util.Map.entry(practice + "/submit", "{\"expectedRevision\":1,\"acceptUnanswered\":true}"),
                java.util.Map.entry(job + "/retry","{}"), java.util.Map.entry(job + "/cancel","{}"));
        for (var input : bodies.entrySet()) {
            var response = request("POST", input.getKey(), b, input.getValue(), "privacy-matrix-key");
            assertEquals(404, response.statusCode(), input.getKey() + response.body());
        }
        var cancel = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/files/upload"))
                .header("Authorization", "Bearer " + b).header("Idempotency-Key", "matrix-owner-file").DELETE().build();
        assertEquals(204, http.send(cancel, HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(200, get("/files/current", a).statusCode());
        assertEquals(200, request("POST", job + "/cancel", a, null, null).statusCode());
        files.sweep();
        assertEquals(204, request("POST", "/auth/logout", b, null, null).statusCode());
        assertEquals(200, get(path, a).statusCode());
    }

    @Test
    void replayAlsoRevokesOriginalsFromBeforeImport(@Autowired com.zhixu.privacy.DeletionReplay replay)
            throws Exception {
        String a = token("privacy-import");
        String course = examCourse(a);
        String owner = checked(get("/me", a), 200).get("id").asString();
        String body = "{\"courseId\":\"" + course + "\",\"title\":\"text\",\"text\":\"1. [判断题] 甲\"}";
        String draft = checked(request("POST","/drafts/text",a,body,"restore-draft-key"),201).get("id").asString();
        var file = checked(upload(a, course, "test.pdf", sample("standard.pdf"), "restore-original"), 202);
        String id = file.at("/file/id").asString();
        String filePath = "/files/" + id;
        String objectKey = jdbc.queryForObject("SELECT object_key FROM stored_file WHERE id=?", String.class, id);
        var object = java.nio.file.Path.of("target/upload-it", objectKey);
        assertEquals(204, request("DELETE", "/drafts/" + draft, a, null, "\"1\"").statusCode());
        assertEquals(204, request("DELETE", filePath, a, null, null).statusCode());
        var ledger = java.nio.file.Files.createTempFile("zhixu-import", ".tsv");
        var lines = jdbc.query("""
                SELECT user_id,scope,resource_id,request_key,HEX(receipt_token_digest),created_at,expires_at
                FROM deletion_request WHERE user_id=? ORDER BY id
                """, (r, i) -> String.join("\t",r.getString(1),r.getString(2),r.getString(3),r.getString(4),
                        r.getString(5),r.getString(6),r.getString(7)), owner);
        assertEquals(2, lines.size());
        java.nio.file.Files.write(ledger, lines);
        jdbc.update("DELETE FROM deletion_request WHERE user_id=?", owner);
        jdbc.update("UPDATE stored_file SET status='READY' WHERE id=?", id);
        jdbc.update("UPDATE parse_job SET status='QUEUED' WHERE file_id=?", id);
        jdbc.update("""
                UPDATE import_draft SET status='REVIEW',source_excerpt='sample',candidates=JSON_ARRAY(),
                    expires_at=NOW()+INTERVAL 1 DAY WHERE id=?
                """, draft);
        java.nio.file.Files.write(object, sample("standard.pdf"));
        assertThrows(IllegalStateException.class, () -> replay.replay(ledger, 3));
        assertEquals(200, get(filePath, a).statusCode());
        replay.replay(ledger, 2);
        String renewed = token("privacy-import");
        error(get(filePath + "/content", renewed), 410, "RESOURCE_GONE");
        error(get("/drafts/" + draft, renewed), 410, "RESOURCE_GONE");
        assertEquals("CANCELLED", jdbc.queryForObject("SELECT status FROM parse_job WHERE file_id=?", String.class, id));
        files.sweep();
        assertFalse(java.nio.file.Files.exists(object));
        java.nio.file.Files.delete(ledger);
    }

    private String publishSample(String token, String questions) throws Exception {
        var course = examCourse(token);
        var created = request("POST", "/papers", token,
                "{\"title\":\"自测\",\"courseId\":\"" + course + "\"}", "sample-paper-step19");
        var paper = json.readTree(created.body()).get("id").asString();
        var path = "/papers/" + paper;
        assertEquals(200, request("PUT", path + "/draft", token, questions, "\"1\"").statusCode());
        assertEquals(200, publish(path, token, 2).statusCode());
        return paper;
    }

    private JsonNode begin(String token, String paper, String type) throws Exception {
        var body = "{\"paperId\":\"" + paper + "\",\"mode\":" +
                (type == null ? "\"ORDERED\"}" : "\"BY_TYPE\",\"type\":\"" + type + "\"}");
        var response = request("POST", "/practices", token, body, "step19-practice-" + type);
        assertEquals(201, response.statusCode(), response.body());
        return json.readTree(response.body());
    }

    private HttpResponse<String> answer(String token, JsonNode run, int index, String answer) throws Exception {
        return request("PUT", "/practices/" + run.at("/practice/id").asString() +
                "/answers/" + run.get("items").get(index).get("id").asString(), token,
                "{\"expectedRevision\":0,\"answer\":" + answer + "}", null);
    }

    private JsonNode checked(HttpResponse<String> response, int status) {
        assertEquals(status, response.statusCode(), response.body());
        return json.readTree(response.body());
    }

    @Test
    void wrongBookIsScopedVersionedAndOnlyCountsIndependentAttempts() throws Exception {
        var a = token("wrong-book-a");
        var b = token("wrong-book-b");
        var paper = publishSample(a, SAMPLE);
        var run = begin(a, paper, null);
        String base = "/practices/" + run.at("/practice/id").asString();
        String submit = "{\"expectedRevision\":1,\"acceptUnanswered\":true}";
        var receipt = checked(request("POST", base + "/submit", a, submit, "book-submit-first"), 200);
        assertEquals(receipt, checked(request("POST", base + "/submit", a, submit, "book-submit-again"), 200));
        String scope = "?paperId=" + paper + "&courseId=" + run.at("/practice/courseId").asString();
        String book = "/wrong-items";
        assertEquals(3, checked(get(book + "/summary" + scope, a), 200).get("learning").intValue());
        var first = checked(get(book + "?limit=1", a), 200);
        String cursor = first.get("nextCursor").asString();
        assertEquals(2, checked(get(book + "?cursor=" + cursor, a), 200).get("items").size());
        error(get(book + "?sort=RECENT&cursor=" + cursor, a), 400, "INVALID_CURSOR");
        error(get(book + "?cursor=" + cursor, b), 400, "INVALID_CURSOR");
        var filtered = checked(get(book + scope + "&type=MULTIPLE&status=LEARNING&sort=RECENT", a), 200);
        assertEquals(1, filtered.get("items").size());
        String id = filtered.at("/items/0/id").asString();
        String path = book + "/" + id;
        String retry = "{\"mode\":\"WRONG_RETRY\",\"wrongItemId\":\"" + id + "\"}";
        String patch = "{\"note\":\"关于 y 轴\",\"status\":\"MASTERED\"}";
        String tag = "\"1\"";
        assertEquals(0, checked(get(book, b), 200).get("items").size());
        for (String url : List.of(path, path + "/attempts", book + scope, book + "/summary?paperId=" + paper))
            error(get(url, b), 404, "NOT_FOUND");
        error(request("PATCH", path, b, patch, tag), 404, "NOT_FOUND");
        error(request("DELETE", path, b, null, tag), 404, "NOT_FOUND");
        error(request("POST", "/practices", b, retry, "book-other-retry"), 404, "NOT_FOUND");
        error(request("PUT", path, a, patch, null), 428, "VERSION_REQUIRED");
        error(request("PUT", path, a, "{\"count\":900}", tag), 400, "VALIDATION_ERROR");
        var mastered = checked(request("PATCH", path, a, patch, tag), 200);
        assertEquals(1, mastered.get("count").intValue());
        assertEquals(1, checked(get(book + "/summary", a), 200).get("mastered").intValue());
        error(request("DELETE", path, a, null, tag), 412, "VERSION_CONFLICT");
        var published = "/papers/" + paper;
        checked(request("PUT", published + "/draft", a, SAMPLE.replace("偶函数", "新版题面"), "\"3\""), 200);
        checked(publish(published, a, 4), 200);
        var detail = checked(get(path, a), 200);
        assertTrue(detail.at("/wrongItem/historical").booleanValue());
        assertTrue(detail.at("/question/stem").asString().contains("偶函数"));
        String key = "book-retry-creation";
        var next = checked(request("POST", "/practices", a, retry, key), 201);
        assertEquals(next, checked(request("POST", "/practices", a, retry, key), 200));
        assertEquals(run.at("/practice/paperVersionId"), next.at("/practice/paperVersionId"));
        assertEquals(1, next.get("items").size());
        assertEquals(1, next.at("/items/0/position").intValue());
        assertEquals(detail.at("/question/stem"), next.at("/items/0/stem"));
        assertFalse(next.at("/items/0").has("referenceAnswer"));
        String again = "/practices/" + next.at("/practice/id").asString();
        assertEquals(1, checked(get(path + "/attempts", a), 200).get("items").size());
        checked(request("POST", again + "/submit", a, submit, "book-retry-answer"), 200);
        checked(request("POST", again + "/submit", a, submit, "book-retry-replay"), 200);
        var top = checked(get(book, a), 200).at("/items/0");
        assertEquals(id, top.get("id").asString());
        assertEquals(2, top.get("count").intValue());
        assertEquals("LEARNING", top.get("status").asString());
        assertEquals("关于 y 轴", top.get("note").asString());
        var recent = checked(get(path + "/attempts?limit=1", a), 200);
        assertEquals(next.at("/practice/id"), recent.at("/items/0/practiceId"));
        var old = checked(get(path + "/attempts?cursor=" + recent.get("nextCursor").asString(), a), 200);
        assertEquals(run.at("/practice/id"), old.at("/items/0/practiceId"));
        var pending = checked(request("POST", "/practices", a, retry, "book-retry-pending"), 201);
        assertEquals(204, request("DELETE", path, a, null, "\"3\"").statusCode());
        error(get(path, a), 404, "NOT_FOUND");
        error(request("POST", "/practices", a, retry, "book-retry-removed"), 404, "NOT_FOUND");
        assertEquals(next.at("/practice/id"), checked(request("POST", "/practices", a, retry, key), 200).at("/practice/id"));
        checked(request("POST", again + "/submit", a, submit, "book-repeat-removed"), 200);
        assertEquals(0, checked(get(book + "?type=MULTIPLE", a), 200).get("items").size());
        assertEquals(3, checked(get(base + "/result", a), 200).get("wrongItems").intValue());
        checked(request("POST", "/practices/" + pending.at("/practice/id").asString() + "/submit",
                a, submit, "book-new-contribution"), 200);
        var fresh = checked(get(book + "?type=MULTIPLE", a), 200).at("/items/0");
        assertNotEquals(id, fresh.get("id").asString());
        assertTrue(fresh.get("note").isNull());
        assertEquals(1, fresh.get("count").intValue());
        assertEquals(3, checked(get(book + "/" + fresh.get("id").asString() + "/attempts", a), 200).get("items").size());
    }

    @Test
    void correctingTheLatestRetryRestoresTheEarlierContributionAndTime() throws Exception {
        var token = token("book-correct-retry");
        var first = begin(token, publishSample(token, SAMPLE), "SHORT");
        String base = "/practices/" + first.at("/practice/id").asString();
        String submit = "{\"expectedRevision\":1,\"acceptUnanswered\":true}";
        checked(request("POST", base + "/submit", token, submit, "book-original-short"), 200);
        String grade = "/grades/" + checked(get(base + "/result", token), 200).at("/items/0/grade/id").asString();
        checked(request("PUT", grade, token, "{\"score\":0.5}", "\"1\""), 200);
        var entry = checked(get("/wrong-items", token), 200).at("/items/0");
        String id = entry.get("id").asString();
        var retry = checked(request("POST", "/practices", token,
                "{\"mode\":\"WRONG_RETRY\",\"wrongItemId\":\"" + id + "\"}", "book-short-retry"), 201);
        String next = "/practices/" + retry.at("/practice/id").asString();
        checked(request("POST", next + "/submit", token, submit, "book-short-retry-submit"), 200);
        String second = "/grades/" + checked(get(next + "/result", token), 200).at("/items/0/grade/id").asString();
        checked(request("PUT", second, token, "{\"score\":0}", "\"1\""), 200);
        var both = checked(get("/wrong-items/" + id, token), 200).get("wrongItem");
        assertEquals(2, both.get("count").intValue());
        assertNotEquals(entry.get("lastWrongAt"), both.get("lastWrongAt"));
        checked(request("PUT", second, token, "{\"score\":1}", "\"2\""), 200);
        var corrected = checked(get("/wrong-items/" + id, token), 200).get("wrongItem");
        assertEquals(1, corrected.get("count").intValue());
        assertEquals(entry.get("lastWrongAt"), corrected.get("lastWrongAt"));
        assertEquals(2, checked(get("/wrong-items/" + id + "/attempts", token), 200).get("items").size());
        assertEquals(0, checked(get(next + "/result", token), 200).get("wrongItems").intValue());
    }

    @Test
    void selfGradeChangesDoNotRecreateDiscardedContributions() throws Exception {
        var a = token("book-self");
        var run = begin(a, publishSample(a, SAMPLE), "SHORT");
        String base = "/practices/" + run.at("/practice/id").asString();
        checked(request("POST", base + "/submit", a, "{\"expectedRevision\":1,\"acceptUnanswered\":true}",
                "book-self-submit"), 200);
        var grade = "/grades/" + checked(get(base + "/result", a), 200).at("/items/0/grade/id").asString();
        String book = "/wrong-items";
        assertEquals(0, checked(get(book, a), 200).get("items").size());
        checked(request("PUT", grade, a, "{\"score\":0.2}", "\"1\""), 200);
        var entry = checked(get(book, a), 200).at("/items/0");
        String path = book + "/" + entry.get("id").asString();
        checked(request("PUT", path, a, "{\"status\":\"MASTERED\"}", "\"1\""), 200);
        checked(request("PUT", grade, a, "{\"score\":0.5}", "\"2\""), 200);
        var after = checked(get(path, a), 200).get("wrongItem");
        assertEquals(entry.get("lastWrongAt"), after.get("lastWrongAt"));
        assertEquals("MASTERED", after.get("status").asString());
        assertEquals(1, after.get("count").intValue());
        assertEquals(204, request("DELETE", path, a, null, "\"2\"").statusCode());
        checked(request("PUT", grade, a, "{\"score\":0.5}", "\"3\""), 200);
        checked(request("PUT", grade, a, "{\"score\":0.6}", "\"3\""), 200);
        assertEquals(0, checked(get(book, a), 200).get("items").size());
        checked(request("PUT", grade, a, "{\"score\":1}", "\"4\""), 200);
        checked(request("PUT", grade, a, "{\"score\":0}", "\"5\""), 200);
        assertEquals(1, checked(get(book, a), 200).at("/items/0/count").intValue());
        checked(request("PUT", grade, a, "{\"score\":1}", "\"6\""), 200);
        assertEquals(0, checked(get(book, a), 200).get("items").size());
    }

    @Test
    void samePaperMultipleSubmissionsKeepLatestProgressAndDistinctMistakes() throws Exception {
        var token = token("statistics-progress");
        var paper = publishSample(token, SAMPLE);
        var first = begin(token, paper, "SHORT");
        var firstId = first.at("/practice/id").asString();
        var submit = """
                {"expectedRevision":1,"acceptUnanswered":true}
                """;
        checked(request("POST", "/practices/" + firstId + "/submit", token, submit, "stats-pending-21"), 200);
        var path = "/statistics?paperId=" + paper;
        var pending = checked(get(path, token), 200);
        assertTrue(pending.get("hasData").asBoolean());
        assertTrue(pending.get("correctRate").isNull());
        assertEquals(1, pending.get("pendingSelfItems").intValue());
        for (int i = 0; i < 2; i++) {
            var run = checked(request("POST", "/practices", token, """
                    {"mode":"ORDERED","paperId":"%s"}
                    """.formatted(paper), "stats-ordered-21-" + i), 201);
            String id = run.at("/practice/id").asString();
            checked(request("POST", "/practices/" + id + "/submit", token, submit, "stats-submit-21-" + i), 200);
            var stats = checked(get(path, token), 200);
            assertEquals(i + 2, stats.get("submittedPractices").intValue());
            assertEquals(3 * (i + 1), stats.get("gradedItems").intValue());
            assertEquals(0, stats.get("answeredItems").intValue());
            assertEquals(3, stats.get("wrongItems").intValue());
            assertEquals(id, stats.at("/latestPaperPractice/id").asString());
        }
        var next = begin(token, paper, "SINGLE");
        assertEquals(200, answer(token, next, 0, """
                {"optionKeys":["B"]}
                """).statusCode());
        var stats = checked(get(path, token), 200);
        assertEquals(3, stats.get("submittedPractices").intValue());
        assertEquals(1, stats.get("paperProgress").size());
        assertEquals("IN_PROGRESS", stats.at("/paperProgress/0/status").asString());
        assertEquals(1, stats.at("/paperProgress/0/answeredCount").intValue());
    }

    @Test
    void appendixBConcurrentSubmissionRollbackHistoryAndCorrection(
            @Autowired GradingService grading, @Autowired TransactionTemplate transactions) throws Exception {
        var token = token("appendix-b");
        var other = token("appendix-other");
        var paper = publishSample(token, SAMPLE);
        var run = begin(token, paper, null);
        long practice = Long.parseLong(run.at("/practice/id").asString());
        long owner = jdbc.queryForObject("SELECT user_id FROM practice WHERE id=?", Long.class, practice);
        var base = "/practices/" + practice;
        var submit = base + "/submit";
        var result = base + "/result";
        String body = "{\"expectedRevision\":5,\"acceptUnanswered\":false}";
        error(get(result, token), 409, "NOT_SUBMITTED");
        error(request("POST", submit, token, body, "submit-step19-old"), 409, "ANSWER_VERSION_CONFLICT");
        error(request("POST", submit, token, body.replace("5", "1"), "submit-step19-empty"),
                409, "UNANSWERED_CONFIRMATION_REQUIRED");
        assertEquals(422, answer(token, run, 1, "{\"optionKeys\":[\"A\",\"A\",\"C\"]}").statusCode());
        var answers = List.of("{\"optionKeys\":[\"B\"]}", "{\"optionKeys\":[\"A\"]}", "{\"value\":true}", "{\"text\":\"切线斜率\"}");
        for (int i = 0; i < 4; i++) assertEquals(200, answer(token, run, i, answers.get(i)).statusCode());

        transactions.executeWithoutResult(tx -> {
            grading.submit(owner, practice, "submit-step19-key-0", json.readTree(body));
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM wrong_occurrence WHERE practice_id=?", Integer.class, practice));
            tx.setRollbackOnly();
        });
        for (String table : List.of("submission", "grade", "wrong_item", "wrong_occurrence"))
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE user_id=?", Integer.class, owner));
        assertEquals(run.get("items").size(), json.readTree(get(base, token).body()).at("/practice/answeredCount").intValue());

        var pool = Executors.newFixedThreadPool(6);
        var receipts = new HashSet<String>();
        try {
            var start = new CyclicBarrier(6);
            var writes = new ArrayList<Future<HttpResponse<String>>>();
            for (int i = 0; i < 6; i++) {
                String key = "submit-step19-key-" + i % 3;
                writes.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return request("POST", submit, token, body, key);
                }));
            }
            for (var write : writes) {
                var response = write.get();
                assertEquals(200, response.statusCode(), response.body());
                receipts.add(response.body());
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, receipts.size());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM submission WHERE practice_id=?", Integer.class, practice));
        assertEquals(4, jdbc.queryForObject("SELECT COUNT(*) FROM grade WHERE practice_id=?", Integer.class, practice));
        assertEquals(409, answer(token, run, 0, "null").statusCode());
        var initial = json.readTree(get(result, token).body());
        assertEquals(2, initial.get("gradedScore").intValue());
        assertEquals(3, initial.get("gradedMaxScore").intValue());
        assertEquals(0.6667, initial.get("correctRate").doubleValue());
        assertEquals(1, initial.get("pendingSelfCount").intValue());
        var stats = "/statistics?paperId=" + paper;
        var ungraded = checked(get(stats, token), 200);
        assertEquals(1, ungraded.get("submittedPractices").intValue());
        assertEquals(4, ungraded.get("answeredItems").intValue());
        assertEquals(1, ungraded.get("pendingSelfItems").intValue());
        assertEquals(0.6667, ungraded.get("correctRate").doubleValue());
        var instant = initial.at("/submission/submittedAt").asString();
        assertEquals(ungraded, checked(get(stats + "&from=" + instant, token), 200));
        var before = checked(get(stats + "&to=" + instant, token), 200);
        assertFalse(before.get("hasData").asBoolean());
        assertTrue(before.get("correctRate").isNull());
        assertEquals(ungraded.get("paperProgress"), before.get("paperProgress"));
        error(get(stats + "&from=" + instant + "&to=" + instant, token), 400, "VALIDATION_ERROR");
        error(get(stats, other), 404, "NOT_FOUND");
        assertEquals("PENDING_SELF", initial.at("/items/3/grade/status").asString());
        assertTrue(initial.at("/items/3/grade/score").isNull());
        var self = "/grades/" + initial.at("/items/3/grade/id").asString();
        String full = "{\"score\":1}";
        error(get(result, other), 404, "NOT_FOUND");
        error(request("POST", submit, other, body, "step19-other-submit"), 404, "NOT_FOUND");
        error(request("PUT", self, other, full, "\"1\""), 404, "NOT_FOUND");
        error(request("PUT", "/grades/" + initial.at("/items/0/grade/id").asString(), token, full, "\"1\""),
                409, "NOT_SELF_GRADABLE");
        error(request("PUT", self, token, full, null), 428, "VERSION_REQUIRED");
        for (String score : List.of("-0.01", "1.01", "0.001", "1.000000000000000001"))
            error(request("PUT", self, token, "{\"score\":" + score + "}", "\"1\""), 422, "INVALID_CONTENT");
        assertEquals(200, request("PATCH", self, token, full, "\"1\"").statusCode());
        error(request("PUT", self, token, "{\"score\":0}", "\"1\""), 412, "VERSION_CONFLICT");
        var updated = json.readTree(get(result, token).body());
        assertEquals(3, updated.get("gradedScore").intValue());
        assertEquals(4, updated.get("gradedMaxScore").intValue());
        assertEquals(0.75, updated.get("correctRate").doubleValue());
        assertEquals(0.75, checked(get(stats, token), 200).get("correctRate").doubleValue());
        assertEquals(1, updated.get("wrongItems").intValue());
        assertTrue(receipts.contains(request("POST", submit, token, body, "retry-step19-timeout").body()));
        assertEquals(updated, json.readTree(get(result, token).body()));
        assertEquals(1, jdbc.queryForObject("SELECT wrong_count FROM wrong_item WHERE user_id=?", Integer.class, owner));
        assertEquals(run.at("/items/1/id").asString(), jdbc.queryForObject(
                "SELECT practice_item_id FROM wrong_occurrence WHERE user_id=?", String.class, owner));

        var retry = checked(request("POST", "/practices", token,
                "{\"mode\":\"WRONG_RETRY\",\"wrongItemId\":\"" + updated.at("/items/1/wrongItemId").asString()
                        + "\"}", "appendix-b-retry"), 201);
        assertEquals(200, answer(token, retry, 0, "{\"optionKeys\":[\"C\",\"A\"]}").statusCode());
        var next = "/practices/" + retry.at("/practice/id").asString();
        assertEquals(200, request("POST", next + "/submit", token, body.replace("5", "2"), "retry-set-step19").statusCode());
        var single = json.readTree(get(next + "/result", token).body());
        assertEquals(4, updated.get("fullScoreItems").intValue() + single.get("fullScoreItems").intValue());
        assertEquals(5, updated.get("gradedItems").intValue() + single.get("gradedItems").intValue());
        var combined = checked(get(stats, token), 200);
        assertEquals(2, combined.get("submittedPractices").intValue());
        assertEquals(0.8, combined.get("correctRate").doubleValue());
        assertEquals(1, combined.get("wrongItems").intValue());
        assertEquals(Long.toString(practice), combined.at("/latestPaperPractice/id").asString());
        assertEquals(4, combined.at("/paperProgress/0/answeredCount").intValue());
        var path = "/papers/" + paper;
        var changed = SAMPLE.replace("偶函数", "奇函数").replace("cos(x)", "x³").replace("[\"A\",\"C\"]", "[\"B\",\"C\",\"D\"]");
        assertEquals(200, request("PUT", path + "/draft", token, changed, "\"3\"").statusCode());
        assertEquals(200, publish(path, token, 4).statusCode());
        assertEquals(updated, json.readTree(get(result, token).body()));
        assertEquals(200, request("PUT", self, token, "{\"score\":0.25}", "\"2\"").statusCode());
        assertEquals(2.25, json.readTree(get(result, token).body()).get("gradedScore").doubleValue());
        assertEquals(0.6, checked(get(stats, token), 200).get("correctRate").doubleValue());
        assertEquals(200, request("PUT", self, token, "{\"score\":0}", "\"3\"").statusCode());
        assertEquals(2, jdbc.queryForObject("SELECT SUM(wrong_count) FROM wrong_item WHERE user_id=?", Integer.class, owner));
        assertEquals(200, request("PUT", self, token, full, "\"4\"").statusCode());
        assertEquals(1, jdbc.queryForObject("SELECT SUM(wrong_count) FROM wrong_item WHERE user_id=?", Integer.class, owner));
    }

    @Test
    void exactBlanksMissingReferencesAndWrongCountsAcrossAttempts() throws Exception {
        var token = token("grade-blanks");
        var paper = publishSample(token, """
                {"title":"判分边界","questions":[
                  {"type":"FILL","stem":"逐空","maxScore":0.1,"options":[],"autoRule":"EXACT","referenceAnswer":{"blanks":["A","b"]}},
                  {"type":"FILL","stem":"无规则","maxScore":0.2,"options":[],"referenceAnswer":{"blanks":["x"]}},
                  {"type":"TRUE_FALSE","stem":"无答案","maxScore":1,"options":[]},
                  {"type":"SHORT","stem":"简答","maxScore":1,"options":[],"referenceAnswer":{"text":"答"}},
                  {"type":"ESSAY","stem":"论述","maxScore":1,"options":[],"referenceAnswer":{"text":"答"}},
                  {"type":"CALCULATION","stem":"计算","maxScore":1,"options":[],"referenceAnswer":{"text":"答"}}]}
                """);
        var run = begin(token, paper, null);
        var base = "/practices/" + run.at("/practice/id").asString();
        assertEquals(422, answer(token, run, 0, "{\"blanks\":[\"　\",\" \"]}").statusCode());
        assertEquals(422, answer(token, run, 3, "{\"text\":\"  \"}").statusCode());
        assertEquals(200, answer(token, run, 0, "{\"blanks\":[\"A\",\"b\"]}").statusCode());
        assertEquals(200, answer(token, run, 1, "{\"blanks\":[\"x\"]}").statusCode());
        assertEquals(200, answer(token, run, 2, "{\"value\":false}").statusCode());
        for (int i = 3; i < 6; i++) assertEquals(200, answer(token, run, i, "{\"text\":\"答\"}").statusCode());
        var body = "{\"expectedRevision\":7,\"acceptUnanswered\":false}";
        assertEquals(200, request("POST", base + "/submit", token, body, "grade-blanks-attempt1").statusCode());
        var result = json.readTree(get(base + "/result", token).body());
        assertEquals(5, result.get("pendingSelfCount").intValue());
        assertEquals(1, result.get("fullScoreItems").intValue());
        assertEquals(0, result.get("wrongItems").intValue());
        var self = "/grades/" + result.at("/items/1/grade/id").asString();
        assertEquals(200, request("PUT", self, token, "{\"score\":0.20}", "\"1\"").statusCode());
        assertEquals(0.3, json.readTree(get(base + "/result", token).body()).get("gradedScore").doubleValue());
        assertEquals(200, request("PUT", self, token, "{\"score\":0.10}", "\"2\"").statusCode());

        var second = begin(token, paper, "FILL");
        assertEquals(200, answer(token, second, 0, "{\"blanks\":[\"A\",\" b\"]}").statusCode());
        var next = "/practices/" + second.at("/practice/id").asString();
        var confirm = "{\"expectedRevision\":2,\"acceptUnanswered\":true}";
        assertEquals(200, request("POST", next + "/submit", token, confirm, "grade-blanks-attempt2").statusCode());
        var another = json.readTree(get(next + "/result", token).body());
        assertEquals(1, another.get("wrongItems").intValue());
        assertEquals(1, another.get("unansweredCount").intValue());
        assertEquals(1, another.get("pendingSelfCount").intValue());
        var grade = "/grades/" + another.at("/items/1/grade/id").asString();
        var zero = "{\"score\":0}";
        assertEquals(200, request("PUT", grade, token, zero, "\"1\"").statusCode());
        assertEquals("\"2\"", request("PUT", grade, token, zero, "\"2\"").headers().firstValue("ETag").orElseThrow());
        var counts = "SELECT wrong_count FROM wrong_item WHERE paper_id=? ORDER BY question_version_id";
        assertEquals(List.of(1, 2), jdbc.queryForList(counts, Integer.class, paper));
        assertEquals(200, request("PUT", grade, token, "{\"score\":0.2}", "\"2\"").statusCode());
        assertEquals(List.of(1, 1), jdbc.queryForList(counts, Integer.class, paper));
    }

    @Test
    void practiceRejectsAnEmptyPublishedPaperAndSerializesCompetingAnswers() throws Exception {
        var token = token("practice-concurrency");
        var course = examCourse(token);
        var created = request("POST", "/papers", token,
                "{\"title\":\"自测\",\"courseId\":\"" + course + "\"}", "practice-race-paper");
        var paper = json.readTree(created.body()).get("id").asString();
        var path = "/papers/" + paper;
        String questions = """
                {"title":"自测","questions":[
                  {"type":"TRUE_FALSE","stem":"题一","maxScore":1,"options":[],"referenceAnswer":{"value":true}},
                  {"type":"TRUE_FALSE","stem":"题二","maxScore":1,"options":[],"referenceAnswer":{"value":false}}]}
                """;
        assertEquals(200, request("PUT", path + "/draft", token, questions, "\"1\"").statusCode());
        var version = json.readTree(publish(path, token, 2).body()).get("id").asString();
        var body = "{\"paperId\":\"" + paper + "\",\"mode\":\"RANDOM\"}";
        // Simulate a malformed historical snapshot in the isolated test database.
        jdbc.update("DELETE FROM question_version WHERE paper_id=? AND paper_version_id=?", paper, version);
        error(request("POST", "/practices", token, body, "practice-start-race"), 422, "INVALID_CONTENT");
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM practice WHERE paper_id=?", Integer.class, paper));
        assertEquals(200, request("PUT", path + "/draft", token, questions, "\"3\"").statusCode());
        publish(path, token, 4);
        var started = request("POST", "/practices", token, body, "practice-start-race");
        assertEquals(201, started.statusCode());
        var run = json.readTree(started.body());
        var base = "/practices/" + run.at("/practice/id").asString();
        var answer = base + "/answers/" + run.at("/items/0/id").asString();
        var pool = Executors.newFixedThreadPool(2);
        try {
            var start = new CyclicBarrier(2);
            var writes = new ArrayList<Future<Integer>>();
            for (boolean value : List.of(true, false)) {
                writes.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return request("PUT", answer, token,
                            "{\"expectedRevision\":0,\"answer\":{\"value\":" + value + "}}", null).statusCode();
                }));
            }
            var statuses = List.of(writes.get(0).get(), writes.get(1).get());
            assertEquals(List.of(200, 409), statuses.stream().sorted().toList());
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, json.readTree(get(base, token).body()).at("/items/0/answerRevision").intValue());
        var moved = request("PATCH", base + "/position", token, "{\"position\":2}", "\"2\"");
        assertEquals("\"3\"", moved.headers().firstValue("ETag").orElseThrow());
        error(request("PUT", base + "/position", token, "{\"position\":1}", "\"2\""), 412, "VERSION_CONFLICT");
        assertEquals(2, json.readTree(get(base, token).body()).at("/practice/currentPosition").intValue());
    }

    @Test
    void publishingAnotherVersionPreservesSubmittedAnswersAndGrades() throws Exception {
        var token = token("paper-history");
        var course = examCourse(token);
        var created = request("POST", "/papers", token,
                "{\"title\":\"高数\",\"courseId\":\"" + course + "\"}", "create-test-paper");
        assertEquals(201, created.statusCode());
        var paper = json.readTree(created.body()).get("id").asString();
        String path = "/papers/" + paper;
        error(publish(path, token, 1), 422, "INVALID_CONTENT");
        String body = """
                {"title":"高数","questions":[{"type":"TRUE_FALSE","stem":"一加一等于二",
                "maxScore":2,"options":[],"referenceAnswer":{"value":true}}]}
                """;
        var draft = request("PUT", path + "/draft", token, body, "\"1\"");
        assertEquals("\"2\"", draft.headers().firstValue("ETag").orElseThrow());
        var published = publish(path, token, 2);
        assertEquals("\"3\"", published.headers().firstValue("ETag").orElseThrow());
        var snapshot = path + "/versions/" + json.readTree(published.body()).get("id").asString();
        var before = get(snapshot, token).body();
        var started = request("POST", "/practices", token,
                "{\"paperId\":\"" + paper + "\",\"mode\":\"ORDERED\"}", "practice-test-key");
        assertEquals(201, started.statusCode());
        var result = json.readTree(started.body());
        var practice = result.get("practice").get("id").asString();
        var item = result.get("items").get(0).get("id").asString();
        var answerPath = "/practices/" + practice + "/answers/" + item;
        var accepted = json.readTree(upload(token, course, "load.docx", sample("standard.docx"), "answer-while-parsing").body());
        String job = accepted.at("/job/id").asString();
        var pool = Executors.newSingleThreadExecutor();
        try {
            var parsing = pool.submit(parser::runOnce);
            waitRunning(job);
            var times = new ArrayList<Long>();
            for (int i = 0; i < 20; i++) {
                long start = System.nanoTime();
                var response = request("PUT", answerPath, token,
                        "{\"expectedRevision\":" + i + ",\"answer\":{\"value\":" + (i % 2 == 1) + "}}", null);
                times.add(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
                assertEquals(200, response.statusCode());
                assertEquals(i + 1, json.readTree(response.body()).path("answerRevision").intValue());
            }
            assertFalse(parsing.isDone());
            times.sort(null);
            System.out.println("answer-during-parse n=20 p95-ms=" + times.get(18) + " max-ms=" + times.get(19));
            parsing.get(20, TimeUnit.SECONDS);
            assertEquals("REVIEW", jdbc.queryForObject("SELECT status FROM parse_job WHERE id=?", String.class, job));
            assertEquals(204, request("DELETE", "/files/" + accepted.at("/file/id").asString(), token, null, null).statusCode());
        } finally {
            pool.shutdownNow();
        }

        // Step 19 owns submission and grading. Seed a completed attempt to check its historical joins.
        jdbc.update("UPDATE practice SET status='SUBMITTED' WHERE id=?", practice);
        error(request("PUT", answerPath, token, "{\"expectedRevision\":20,\"answer\":null}", null),
                409, "STATE_CONFLICT");
        error(request("PATCH", "/practices/" + practice + "/position", token, "{\"position\":1}", "\"21\""),
                409, "STATE_CONFLICT");
        jdbc.update("""
                INSERT INTO submission(user_id,practice_id,request_key)
                SELECT user_id,id,'submitted-test-key' FROM practice WHERE id=?
                """, practice);
        jdbc.update("""
                INSERT INTO grade(user_id,practice_id,practice_item_id,status,score)
                SELECT user_id,practice_id,id,'AUTO',2 FROM practice_item WHERE id=?
                """, item);
        var history = """
                SELECT g.*,s.submitted_at,q.id question_id,q.stem,q.max_score,q.reference_answer,a.payload,a.revision answer_rev
                FROM grade g JOIN submission s USING(user_id,practice_id)
                JOIN answer a ON a.user_id=g.user_id AND a.practice_item_id=g.practice_item_id
                JOIN practice_item i ON i.user_id=g.user_id AND i.id=g.practice_item_id
                JOIN question_version q ON q.user_id=i.user_id AND q.id=i.question_version_id
                WHERE g.practice_id=?
                """;
        var grade = jdbc.queryForMap(history, practice);
        var changed = body.replace("等于二", "等于三").replace("true", "false").replace(":2", ":5");
        var nextDraft = request("PUT", path + "/draft", token, changed, "\"3\"");
        assertEquals("\"4\"", nextDraft.headers().firstValue("ETag").orElseThrow());
        assertEquals("\"4\"", get(path + "/draft", token).headers().firstValue("ETag").orElseThrow());
        error(publish(path, token, 3), 412, "VERSION_CONFLICT");
        var next = publish(path, token, 4);
        assertEquals(2, json.readTree(next.body()).get("versionNo").intValue());
        assertEquals(before, get(snapshot, token).body());
        assertEquals(grade, jdbc.queryForMap(history, practice));
        error(request("PUT", answerPath, token, "{\"expectedRevision\":1,\"answer\":null}", null),
                409, "STATE_CONFLICT");
    }

    @Test
    void deletingCourseWithPaperArchivesItAndPreservesHistory() throws Exception {
        String token = token("paper-owner");
        String owner = json.readTree(get("/me", token).body()).get("id").asString();
        jdbc.update("""
                INSERT INTO semester(user_id,name,first_monday,total_weeks,is_current)
                VALUES (?,'春季','2027-03-01',18,1)
                """, owner);
        String semester = jdbc.queryForObject("SELECT id FROM semester WHERE current_owner=?", String.class, owner);
        jdbc.update("INSERT INTO course(user_id,semester_id,name) VALUES (?,?,'数学')", owner, semester);
        String id = jdbc.queryForObject("SELECT id FROM course WHERE user_id=?", String.class, owner);
        jdbc.update("INSERT INTO paper(user_id,course_id,title) VALUES (?,?,'复习卷')", owner, id);
        String path = "/courses/" + id;
        error(request("DELETE", path, token("paper-other"), null, null), 404, "NOT_FOUND");
        var result = request("DELETE", path, token, null, "\"1\"");
        assertEquals(200, result.statusCode());
        assertTrue(json.readTree(result.body()).get("archived").booleanValue());
        assertFalse(json.readTree(get(path, token).body()).get("archivedAt").isNull());
        assertEquals(200, request("PUT", path, token, "{\"archived\":false}", "\"2\"").statusCode());
        assertEquals("复习卷", jdbc.queryForObject("SELECT title FROM paper WHERE user_id=? AND course_id=?",
                String.class, owner, id));
    }
}
