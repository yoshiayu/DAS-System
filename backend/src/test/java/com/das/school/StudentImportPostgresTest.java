package com.das.school;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import com.das.DasApplication;
import com.das.school.StudentImportFiles.Row;
import com.das.school.StudentImports.*;
import java.sql.DriverManager;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.postgresql.PostgreSQLContainer;

class StudentImportPostgresTest {
    @Test
    void importRollsBackAnEarlierUpdateWhenALaterInsertFailsInPostgres() throws Exception {
        String url=System.getenv("DAS_TEST_JDBC_URL");
        String user=System.getenv().getOrDefault("DAS_TEST_DB_USER","das_app");
        String password=System.getenv().getOrDefault("DAS_TEST_DB_PASSWORD","");
        PostgreSQLContainer container=null;
        if (url==null) {
            assumeTrue(DockerClientFactory.instance().isDockerAvailable(),"DockerまたはDAS_TEST_JDBC_URLが必要です。");
            container=new PostgreSQLContainer("postgres:17.12-bookworm");
            container.start();
            url=container.getJdbcUrl();
            user=container.getUsername();
            password=container.getPassword();
        }
        String schema="das_import_test_"+UUID.randomUUID().toString().replace("-","");
        String scopedUrl=url+(url.contains("?")?"&":"?")+"currentSchema="+schema;
        try (var context=new SpringApplicationBuilder(DasApplication.class).run(
            "--server.port=0","--spring.datasource.url="+scopedUrl,"--spring.datasource.username="+user,
            "--spring.datasource.password="+password,"--spring.flyway.schemas="+schema,
            "--spring.jpa.properties.hibernate.default_schema="+schema,"--das.admin-user=import-test",
            "--das.admin-password=import-local-only-password")) {
            var db=context.getBean(JdbcClient.class);
            long classId=db.sql("insert into classes(academic_year,semester,name) values (2026,'後期','検証') returning id").query(Long.class).single();
            long studentId=db.sql("insert into students(class_id,student_number,name) values (?,'001','元の氏名') returning id")
                .param(classId).query(Long.class).single();
            db.sql("""
                ALTER TABLE students ADD CONSTRAINT reject_fixture_number CHECK (student_number <> '999')
                """).update();
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "import-test",null,AuthorityUtils.createAuthorityList("ROLE_ADMIN")));
            var service=context.getBean(StudentImports.class);
            var rows=List.of(new Row(2,"学生",Map.of("studentNumber","001","name","更新後"),false,false),
                new Row(3,"学生",Map.of("studentNumber","999","name","DB制約により拒否"),false,false));
            var plan=service.preview(classId,Mode.UPSERT,rows);
            assertEquals(new Counts(2,1,1,0,0,0,0),plan.counts());
            var failure=assertThrows(ResponseStatusException.class,()->service.commit(new Commit(classId,Mode.UPSERT,rows,plan.revision())));
            assertEquals(409,failure.getStatusCode().value());
            assertTrue(failure.getReason().contains("学生 3行目"));
            assertEquals("元の氏名",db.sql("select name from students where id=?").param(studentId).query(String.class).single());
            assertEquals(1,db.sql("select count(*) from students where class_id=?").param(classId).query(Integer.class).single());
            assertEquals(0,db.sql("select count(*) from audit_logs where class_id=?").param(classId).query(Integer.class).single());
        } finally {
            SecurityContextHolder.clearContext();
            try (var connection=DriverManager.getConnection(url,user,password);var sql=connection.createStatement()) {
                sql.execute("drop schema if exists "+schema+" cascade");
            } finally {
                if (container!=null) container.stop();
            }
        }
    }
}
