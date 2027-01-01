package com.zhixu;

import com.zhixu.common.IdempotentCreation;
import com.zhixu.common.web.ApiError;
import org.springframework.test.context.ActiveProfiles;

import java.sql.SQLException;
import java.util.UUID;
import javax.sql.DataSource;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Import(DatabaseSmokeIT.MapperConfiguration.class)
class DatabaseSmokeIT {
    @Autowired
    private DataSource dataSource;

    @Autowired
    private ProbeMapper probes;

    @Autowired
    private TransactionTemplate transactions;

    @Test
    void migratesSchemaAndRollsBackMyBatisWrite() {
        var jdbc = new JdbcTemplate(dataSource);
        assertEquals(1, jdbc.queryForObject("SELECT 1", Integer.class));
        assertEquals("+00:00", jdbc.queryForObject("SELECT @@session.time_zone", String.class));
        assertEquals("zhixu_smoke", jdbc.queryForObject("SELECT DATABASE()", String.class));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '1' AND success = 1",
                Integer.class));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '2' AND success = 1",
                Integer.class));

        String id = UUID.randomUUID().toString();
        assertThrows(RollbackProbe.class, () -> transactions.executeWithoutResult(status -> {
            assertEquals(1, probes.insert(id, "知序"));
            assertEquals("知序", probes.findMarker(id));
            throw new RollbackProbe();
        }));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM zhixu_bootstrap_probe WHERE probe_id = ?", Integer.class, id));
    }

    @Test
    @Transactional
    void isolatesOwnersCoursesAndQuestionVersions() {
        var jdbc = new JdbcTemplate(dataSource);
        seedLibrary(jdbc);

        assertEquals(2, jdbc.queryForObject(
                "SELECT COUNT(*) FROM course WHERE name = '高等数学'", Integer.class));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM course WHERE user_id = 101 AND name = '高等数学'", Integer.class));
        assertEquals(3, jdbc.queryForObject(
                "SELECT COUNT(*) FROM question_version WHERE position = 1", Integer.class));
        jdbc.update("""
                INSERT INTO question_version (user_id, paper_id, paper_version_id, position,
                    question_type, stem, max_score, source_location)
                VALUES (101, 421, 431, 2, 'SHORT', '另一节第一题', 2,
                        '{"kind":"TEXT","section":"B","originalNumber":"1"}')
                """);
        assertEquals(2, jdbc.queryForObject("""
                SELECT COUNT(*) FROM question_version
                WHERE user_id = 101 AND paper_version_id = 431
                    AND JSON_UNQUOTE(JSON_EXTRACT(source_location, '$.originalNumber')) = '1'
                """, Integer.class));
        assertRejected(jdbc, 1062, """
                INSERT INTO question_version (user_id, paper_id, paper_version_id, position, question_type, stem, max_score)
                VALUES (101, 421, 431, 1, 'SINGLE', '重复题序', 2)
                """);
        assertRejected(jdbc, 1452, """
                INSERT INTO course (user_id, semester_id, name) VALUES (101, 112, '越权学期')
                """);
        assertRejected(jdbc, 1062, """
                INSERT INTO semester (user_id, name, first_monday, total_weeks, is_current)
                VALUES (101, '第二个当前学期', '2027-03-01', 18, 1)
                """);
        assertRejected(jdbc, 1452, """
                INSERT INTO schedule
                    (user_id, semester_id, course_id, weekday, start_slot, end_slot, start_week, end_week)
                VALUES (101, 112, 122, 1, 1, 1, 1, 18)
                """);
        assertRejected(jdbc, 1452, "UPDATE paper SET current_version_id = 432 WHERE id = 421");
        assertRejected(jdbc, 1452, """
                INSERT INTO exam (user_id, course_id, review_paper_id, title, starts_at, ends_at)
                VALUES (101, 121, 422, '越权试卷', '2027-06-25 01:00:00', '2027-06-25 03:00:00')
                """);
        assertRejected(jdbc, 1452, """
                INSERT INTO exam (user_id, course_id, review_paper_id, title, starts_at, ends_at)
                VALUES (101, 123, 421, '同账号跨课程', '2027-06-25 01:00:00', '2027-06-25 03:00:00')
                """);
        assertRejected(jdbc, 3819, """
                INSERT INTO exam (user_id, review_paper_id, title, starts_at, ends_at)
                VALUES (101, 422, '空课程不能绕过外键', '2027-06-25 01:00:00', '2027-06-25 03:00:00')
                """);

        jdbc.update("""
                INSERT INTO exam (id, user_id, course_id, review_paper_id, title, starts_at, ends_at)
                VALUES (321, 101, 121, 421, '高数期末', '2027-06-25 01:00:00', '2027-06-25 03:00:00')
                """);
        jdbc.update("UPDATE course SET archived_at = UTC_TIMESTAMP(6) WHERE user_id = 101 AND id = 121");
        assertEquals(421L, jdbc.queryForObject("SELECT review_paper_id FROM exam WHERE id = 321", Long.class));
        assertRejected(jdbc, 1451, "DELETE FROM course WHERE id = 121");
    }

    @Test
    @Transactional
    void enforcesOneSubmissionOneWrongBucketAndOneContribution() {
        var jdbc = new JdbcTemplate(dataSource);
        seedLibrary(jdbc);
        jdbc.update("""
                INSERT INTO practice (id, user_id, course_id, paper_id, paper_version_id, mode)
                VALUES (601, 101, 121, 421, 431, 'ORDERED')
                """);
        assertRejected(jdbc, 1452, """
                INSERT INTO practice_item
                    (user_id, practice_id, paper_id, paper_version_id, question_version_id, position)
                VALUES (101, 601, 421, 431, 443, 1)
                """);
        jdbc.update("""
                INSERT INTO practice_item
                    (id, user_id, practice_id, paper_id, paper_version_id, question_version_id, position)
                VALUES (611, 101, 601, 421, 431, 441, 1)
                """);
        jdbc.update("""
                INSERT INTO answer (user_id, practice_id, practice_item_id, revision, payload)
                VALUES (101, 601, 611, 1, '{"optionKeys":["bx"]}')
                """);
        assertRejected(jdbc, 1452, """
                INSERT INTO submission (user_id, practice_id, request_key)
                VALUES (102, 601, 'foreign-submit-key')
                """);
        jdbc.update("""
                INSERT INTO submission (id, user_id, practice_id, request_key)
                VALUES (631, 101, 601, 'first-submit-key')
                """);
        assertRejected(jdbc, 1062, """
                INSERT INTO submission (user_id, practice_id, request_key)
                VALUES (101, 601, 'different-submit-key')
                """);
        assertEquals(631L, jdbc.queryForObject(
                "SELECT id FROM submission WHERE user_id = 101 AND practice_id = 601", Long.class));
        jdbc.update("""
                INSERT INTO grade (user_id, practice_id, practice_item_id, status, score)
                VALUES (101, 601, 611, 'AUTO', 0)
                """);
        jdbc.update("""
                INSERT INTO wrong_item
                    (id, user_id, course_id, paper_id, paper_version_id, question_version_id,
                     question_type, wrong_count, last_wrong_at)
                VALUES
                    (651, 101, 121, 421, 431, 441, 'SINGLE', 1, UTC_TIMESTAMP(6)),
                    (652, 102, 122, 422, 432, 442, 'SINGLE', 1, UTC_TIMESTAMP(6)),
                    (653, 101, 121, 421, 433, 443, 'SINGLE', 1, UTC_TIMESTAMP(6))
                """);
        assertRejected(jdbc, 1062, """
                INSERT INTO wrong_item
                    (user_id, course_id, paper_id, paper_version_id, question_version_id,
                     question_type, wrong_count, last_wrong_at)
                VALUES (101, 121, 421, 431, 441, 'SINGLE', 1, UTC_TIMESTAMP(6))
                """);
        String contribution = """
                INSERT INTO wrong_occurrence
                    (user_id, practice_id, practice_item_id, question_version_id, wrong_item_id, occurred_at)
                VALUES (101, 601, 611, 441, 651, UTC_TIMESTAMP(6))
                """;
        jdbc.update(contribution);
        assertRejected(jdbc, 1062, contribution);
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM wrong_occurrence WHERE user_id = 101 AND practice_item_id = 611",
                Integer.class));

        jdbc.update("""
                INSERT INTO todo_series (id, user_id, title, first_due_local)
                VALUES (701, 101, '每周复习', '2027-03-04 20:30:00')
                """);
        String occurrence = """
                INSERT INTO todo (user_id, series_id, occurrence_at, title, due_at)
                VALUES (101, 701, '2027-03-04 12:30:00', '本周复习', '2027-03-04 12:30:00')
                """;
        jdbc.update(occurrence);
        assertRejected(jdbc, 1062, occurrence);
        assertRejected(jdbc, 1452, occurrence.replace("101, 701", "102, 701"));
    }

    @Test
    @Transactional
    void usesUnhintedPaginationIndexesAndKeepsTimestampTiesStable() {
        var jdbc = new JdbcTemplate(dataSource);
        seedLibrary(jdbc);
        jdbc.update("""
                INSERT INTO exam (id, user_id, course_id, title, starts_at, ends_at)
                WITH RECURSIVE seq AS (SELECT 1 AS n UNION ALL SELECT n + 1 FROM seq WHERE n < 500)
                SELECT 1000 + n, 101, 121, '分页考试', '2027-06-25 01:00:00', '2027-06-25 03:00:00' FROM seq
                UNION ALL
                SELECT 2000 + n, 102, 122, '另一账号考试', '2027-06-25 01:00:00', '2027-06-25 03:00:00' FROM seq
                """);
        jdbc.update("""
                INSERT INTO paper (id, user_id, course_id, title, updated_at)
                WITH RECURSIVE seq AS (SELECT 1 AS n UNION ALL SELECT n + 1 FROM seq WHERE n < 500)
                SELECT 1000 + 2 * n, 101, 121, '分页试卷', '2027-03-04 12:30:00' FROM seq
                UNION ALL
                SELECT 999 + 2 * n, 101, 123, '同账号另一课程', '2027-03-04 12:30:00' FROM seq
                UNION ALL
                SELECT 2000 + n, 102, 122, '另一账号试卷', '2027-03-04 12:30:00' FROM seq
                """);
        jdbc.update("""
                INSERT INTO question_version (id,user_id,paper_id,paper_version_id,position,question_type,stem,max_score)
                WITH RECURSIVE seq AS (SELECT 1 AS n UNION ALL SELECT n + 1 FROM seq WHERE n < 500)
                SELECT 2000+n,101,421,431,n+1,IF(n%5=0,'SHORT','SINGLE'),'错题分页',1 FROM seq
                """);
        jdbc.update("""
                INSERT INTO wrong_item(user_id,course_id,paper_id,paper_version_id,question_version_id,
                                       question_type,wrong_count,last_wrong_at)
                SELECT user_id,121,paper_id,paper_version_id,id,question_type,position%7+1,'2027-03-04 12:30:00'
                FROM question_version WHERE user_id=101 AND id>2000
                """);
        jdbc.update("""
                INSERT INTO paper_version(id,user_id,paper_id,version_no,title,published_at)
                SELECT 10000+id,user_id,id,1,title,UTC_TIMESTAMP(6) FROM paper
                WHERE user_id=101 AND course_id=121 AND id>1000
                """);
        jdbc.update("""
                INSERT INTO practice(id,user_id,course_id,paper_id,paper_version_id,mode,status,updated_at)
                WITH RECURSIVE seq AS (SELECT 1 n UNION ALL SELECT n+1 FROM seq WHERE n<500)
                SELECT 5000+n,101,121,IF(n<=5,421,1000+2*n),IF(n<=5,431,11000+2*n),
                    'ORDERED',IF(n<=400,'SUBMITTED','IN_PROGRESS'),
                    '2027-03-04 12:30:00' + INTERVAL n MINUTE FROM seq
                """);
        jdbc.update("""
                INSERT INTO submission(user_id,practice_id,request_key,submitted_at)
                SELECT user_id,id,CONCAT('stats-',id),updated_at FROM practice
                WHERE user_id=101 AND status='SUBMITTED'
                """);
        assertIndex(jdbc, """
                SELECT practice_id FROM submission WHERE user_id=101
                  AND submitted_at>='2027-03-04 13:00:00' AND submitted_at<'2027-03-04 13:10:00'
                """, "ix_submission_time");
        assertIndex(jdbc, """
                SELECT id FROM practice WHERE user_id=101 AND status='IN_PROGRESS'
                ORDER BY updated_at DESC,id DESC LIMIT 1
                """, "ix_practice_status_page");
        assertIndex(jdbc, """
                SELECT id FROM practice WHERE user_id=101 AND paper_id=421 AND mode<>'WRONG_RETRY'
                ORDER BY updated_at DESC,id DESC LIMIT 1
                """, "ix_practice_paper_page");

        String wrongPage = "SELECT id FROM wrong_item WHERE user_id=101 AND question_type='SHORT' ORDER BY ";
        assertIndex(jdbc, wrongPage + "wrong_count DESC,last_wrong_at DESC,id DESC LIMIT 20", "ix_wrong_type_frequency");
        assertIndex(jdbc, wrongPage + "last_wrong_at DESC,id DESC LIMIT 20", "ix_wrong_type_recent");

        String examPage = """
                SELECT id FROM exam WHERE user_id = 101
                    AND (starts_at > '2027-06-25 01:00:00'
                        OR (starts_at = '2027-06-25 01:00:00' AND id > 1200))
                ORDER BY starts_at, id LIMIT 20
                """;
        assertIndex(jdbc, examPage, "ix_exam_page");
        var examIds = jdbc.queryForList(examPage, Long.class);
        assertEquals(20, examIds.size());
        assertEquals(1201L, examIds.get(0));
        assertEquals(1220L, examIds.get(19));

        String paperPage = """
                SELECT id, course_id, updated_at FROM paper WHERE user_id = 101 AND course_id = 121
                    AND (updated_at < '2027-03-04 12:30:00'
                        OR (updated_at = '2027-03-04 12:30:00' AND id < 1400))
                ORDER BY updated_at DESC, id DESC LIMIT 20
                """;
        assertIndex(jdbc, paperPage, "ix_paper_course_page");
        var paperIds = jdbc.query(paperPage, (row, index) -> row.getLong("id"));
        assertEquals(20, paperIds.size());
        assertEquals(1398L, paperIds.get(0));
        assertEquals(1360L, paperIds.get(19));
    }

    private static void seedLibrary(JdbcTemplate jdbc) {
        jdbc.update("""
                INSERT INTO app_user (id, appid, openid)
                VALUES (101, 'test-app', 'owner-a'), (102, 'test-app', 'owner-b')
                """);
        jdbc.update("""
                INSERT INTO semester (id, user_id, name, first_monday, total_weeks, is_current)
                VALUES (111, 101, '春季', '2027-03-01', 18, TRUE), (112, 102, '春季', '2027-03-01', 18, TRUE)
                """);
        jdbc.update("""
                INSERT INTO course (id, user_id, semester_id, name)
                VALUES (121, 101, 111, '高等数学'), (122, 102, 112, '高等数学'), (123, 101, 111, '线性代数')
                """);
        jdbc.update("""
                INSERT INTO lesson_slot (user_id, semester_id, slot_no, starts_at, ends_at)
                VALUES (101, 111, 1, '08:00', '08:45'), (102, 112, 1, '08:00', '08:45')
                """);
        jdbc.update("""
                INSERT INTO paper (id, user_id, course_id, title)
                VALUES (421, 101, 121, '期末复习卷'), (422, 102, 122, '期末复习卷')
                """);
        jdbc.update("""
                INSERT INTO paper_version (id, user_id, paper_id, version_no, title, published_at)
                VALUES (431, 101, 421, 1, '期末复习卷', UTC_TIMESTAMP(6)),
                       (432, 102, 422, 1, '期末复习卷', UTC_TIMESTAMP(6)),
                       (433, 101, 421, 2, '期末复习卷', UTC_TIMESTAMP(6))
                """);
        jdbc.update("""
                INSERT INTO question_version (id, user_id, paper_id, paper_version_id, position, question_type,
                    stem, max_score, reference_answer, auto_rule, source_location)
                VALUES (441, 101, 421, 431, 1, 'SINGLE', '高数第一题', 2, '{"optionKeys":["a2x"]}', 'EXACT',
                        '{"kind":"TEXT","section":"A","originalNumber":"1"}'),
                       (442, 102, 422, 432, 1, 'SHORT', '另一账号第一题', 2, NULL, NULL,
                        '{"kind":"TEXT","section":"A","originalNumber":"1"}'),
                       (443, 101, 421, 433, 1, 'SHORT', '新版第一题', 2, NULL, NULL,
                        '{"kind":"TEXT","section":"B","originalNumber":"1"}')
                """);
    }

    private static void assertRejected(JdbcTemplate jdbc, int mysqlError, String statement) {
        var failure = assertThrows(DataAccessException.class, () -> jdbc.update(statement));
        var cause = assertInstanceOf(SQLException.class, failure.getMostSpecificCause());
        assertEquals(mysqlError, cause.getErrorCode());
    }

    private static void assertIndex(JdbcTemplate jdbc, String query, String index) {
        var plan = jdbc.queryForMap("EXPLAIN " + query);
        assertEquals(index, plan.get("key"), plan::toString);
        assertFalse(String.valueOf(plan.get("Extra")).contains("filesort"), plan::toString);
        System.out.printf("Pagination EXPLAIN: %s, type=%s, Extra=%s%n", index, plan.get("type"), plan.get("Extra"));
    }

    @Autowired
    private IdempotentCreation creation;

    @Test
    @Transactional
    void replaysCreationOnlyWithinOwnerAndSameInput() {
        var jdbc = new JdbcTemplate(dataSource);
        seedLibrary(jdbc);
        String key = "example-create-001";
        assertEquals(121L, creation.create(101, "course", key, "111/math", () -> 121));
        assertEquals(121L, creation.create(101, "course", key, "111/math", () -> {
            throw new AssertionError("replayed insert");
        }));
        assertEquals(122L, creation.create(102, "course", key, "112/math", () -> 122));
        assertEquals(ApiError.IDEMPOTENCY_CONFLICT, assertThrows(ApiError.Failure.class,
                () -> creation.create(101, "course", key, "111/other", () -> 123)).error());
    }

    @TestConfiguration(proxyBeanMethods = false)
    @MapperScan(basePackageClasses = DatabaseSmokeIT.class, annotationClass = Mapper.class)
    static class MapperConfiguration {
    }

    @Mapper
    interface ProbeMapper {
        @Insert("INSERT INTO zhixu_bootstrap_probe (probe_id, marker) VALUES (#{id}, #{marker})")
        int insert(@Param("id") String id, @Param("marker") String marker);

        @Select("SELECT marker FROM zhixu_bootstrap_probe WHERE probe_id = #{id}")
        String findMarker(@Param("id") String id);
    }

    private static class RollbackProbe extends RuntimeException {
    }
}
