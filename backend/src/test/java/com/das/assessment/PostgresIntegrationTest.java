package com.das.assessment;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import java.sql.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.postgresql.PostgreSQLContainer;

class PostgresIntegrationTest {
    private static PostgreSQLContainer container;
    private static Connection connection;
    private static String schema;

    @BeforeAll
    static void migrate() throws SQLException {
        String url=System.getenv("DAS_TEST_JDBC_URL");
        String user=System.getenv().getOrDefault("DAS_TEST_DB_USER","das_app");
        String password=System.getenv().getOrDefault("DAS_TEST_DB_PASSWORD","");
        if (url==null) {
            assumeTrue(DockerClientFactory.instance().isDockerAvailable(),"DockerまたはDAS_TEST_JDBC_URLが必要です。");
            container=new PostgreSQLContainer("postgres:17.12-bookworm");
            container.start();
            url=container.getJdbcUrl(); user=container.getUsername(); password=container.getPassword();
        }
        schema="das_test_"+UUID.randomUUID().toString().replace("-","");
        Flyway.configure().dataSource(url,user,password).schemas(schema).load().migrate();
        connection=DriverManager.getConnection(url,user,password);
        connection.setSchema(schema);
        assertEquals(17,connection.getMetaData().getDatabaseMajorVersion());
    }

    @AfterAll
    static void close() throws SQLException {
        if (connection!=null) {
            try (var current=connection; var sql=current.createStatement()) { sql.execute("drop schema "+schema+" cascade"); }
        }
        if (container!=null) container.stop();
    }

    @Test
    void rubricMasterMatchesPdf() throws SQLException {
        var expected=Map.of("TEAM",List.of(5,4,8,4,4,3,8,4),"PL",List.of(8,8,10,6,4,4),
            "TL",List.of(8,5,5,8,6,4,4),"DL",List.of(8,8,6,6,7,5),
            "DBL",List.of(8,7,7,5,6,4,3),"QAL",List.of(5,8,8,6,4,6,3),
            "INDIVIDUAL",List.of(6,6,4,2,2));
        var actual=new HashMap<String,List<Integer>>();
        try (var stmt=connection.createStatement();
             var rows=stmt.executeQuery("select code,category,points,position,source_page from rubric_items order by category,position")) {
            var pages=Map.of("TEAM",4,"PL",4,"TL",5,"DL",5,"DBL",6,"QAL",6,"INDIVIDUAL",7);
            while(rows.next()) {
                String category=rows.getString("category");
                assertEquals(pages.get(category),rows.getInt("source_page"));
                assertEquals(category+"-%02d".formatted(rows.getInt("position")),rows.getString("code"));
                actual.computeIfAbsent(category,key->new ArrayList<>()).add(rows.getInt("points"));
            }
        }
        assertEquals(expected,actual);
        assertEquals(46,actual.values().stream().mapToInt(List::size).sum());
    }

    @Test
    void checklistMasterMatchesPdf() throws SQLException {
        var actual=new HashMap<String,Integer>();
        try (var stmt=connection.createStatement();
             var rows=stmt.executeQuery("select category,count(*) n,min(due_date)::text due, min(source_page) page from checklist_items group by category")) {
            var pages=Map.of("REQUIREMENTS",11,"PROTOTYPE",11,"APPLICATION",12,"SLIDES",12,"REPOSITORY",13);
            while(rows.next()) {
                String category=rows.getString("category");
                assertEquals(pages.get(category),rows.getInt("page"));
                assertEquals(category.equals("REQUIREMENTS")?"2026-12-22":"2027-01-25",rows.getString("due"));
                actual.put(category,rows.getInt("n"));
            }
        }
        assertEquals(Map.of("REQUIREMENTS",14,"PROTOTYPE",6,"APPLICATION",10,"SLIDES",16,"REPOSITORY",15),actual);
        assertEquals(61,actual.values().stream().mapToInt(Integer::intValue).sum());
    }

    @Test
    void persistedRubricHasUniqueKeysAndPositivePoints() throws SQLException {
        try (var stmt=connection.createStatement()) {
            assertEquals("23505",assertThrows(SQLException.class,()->stmt.executeUpdate(
                "insert into rubric_items select * from rubric_items where code='TEAM-01'")).getSQLState());
            assertEquals("23514",assertThrows(SQLException.class,()->stmt.executeUpdate(
                "update rubric_items set points=0 where code='TEAM-01'")).getSQLState());
            assertEquals("23503",assertThrows(SQLException.class,()->stmt.executeUpdate(
                "update rubric_items set rubric_id='missing' where code='TEAM-01'")).getSQLState());
        }
    }

    @Test
    void teamSizeAllowsOneThroughFiveOnly() throws SQLException {
        try (var stmt=connection.createStatement()) {
            stmt.execute("insert into classes(academic_year,semester,name) values (2026,'後期','人数確認')");
            assertEquals(5,stmt.executeUpdate("""
                insert into teams(class_id,name,project_name,format)
                select classes.id,'team-'||size,'検証',size from classes cross join generate_series(1,5) size where name='人数確認'
                """));
            for (int invalid:List.of(0,6)) {
                assertEquals("23514",assertThrows(SQLException.class,()->stmt.executeUpdate("""
                    insert into teams(class_id,name,project_name,format)
                    select id,'範囲外','検証',%d from classes where name='人数確認'
                    """.formatted(invalid))).getSQLState());
            }
        }
    }

    @Test
    void yeasDraftCoversEachOfficialItemAndRejectsPrematurePublication() throws SQLException {
        try (var stmt=connection.createStatement()) {
            try (var rows=stmt.executeQuery("""
                select count(assessment_code),count(checklist_code),count(*) filter(where exists(
                  select 1 from yeas_criterion_sources s where s.version_id=c.version_id and s.criterion_code=c.code))
                from yeas_criteria c where version_id='YEAS-v1.0-draft.1'
                """)) {
                assertTrue(rows.next());
                assertEquals(46,rows.getInt(1));
                assertEquals(61,rows.getInt(2));
                assertEquals(107,rows.getInt(3));
            }
            assertEquals("23514",assertThrows(SQLException.class,()->stmt.executeUpdate(
                "update yeas_versions set published=true where id='YEAS-v1.0-draft.1'")).getSQLState());
        }
    }
}
