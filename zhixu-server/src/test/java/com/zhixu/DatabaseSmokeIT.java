package com.zhixu;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:${ZHIXU_DB_PORT:13306}/zhixu_smoke"
                + "?sslMode=DISABLED&allowPublicKeyRetrieval=true&connectionTimeZone=UTC",
        "spring.datasource.username=${ZHIXU_SMOKE_DB_USER:zhixu_smoke}",
        "spring.datasource.password=${ZHIXU_SMOKE_DB_PASSWORD}"
})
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
        assertEquals("zhixu_smoke", jdbc.queryForObject("SELECT DATABASE()", String.class));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '1' AND success = 1",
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
