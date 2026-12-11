package com.das.assessment;

import java.util.*;
import com.das.auth.Access;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
class YeasCatalog {
    record Source(String title,String url) {}
    record Criterion(String code,String definition,String purpose,String checkPoints,String passCondition,
                     String improvementCondition,String failCondition,Map<String,String> grades,List<Source> sources) {}
    record Catalog(String version,boolean published,int companyCount,Map<String,Criterion> criteria) {}
    private final JdbcClient db;
    private final Access access;

    YeasCatalog(JdbcClient db,Access access) {
        this.db=db;
        this.access=access;
    }

    Catalog forClass(long classId,String version) {
        access.requireClass(classId);
        var available=db.sql("""
            select v.id from evaluation_sessions s join yeas_versions v on v.rubric_id=s.rubric_id
            where s.class_id=:class and v.id=coalesce(:version,s.yeas_version)
            """).param("class",classId).param("version",version).query(String.class).optional();
        return available.map(this::version).orElseGet(()->version(null));
    }

    Catalog version(String id) {
        if (id==null) return new Catalog(null,false,0,Map.of());
        var metadata=db.sql("select published,company_count from yeas_versions where id=?").param(id).query().singleRow();
        var sources=new HashMap<String,List<Source>>();
        db.sql("""
            select a.criterion_code,s.title,s.url from yeas_criterion_sources a
            join yeas_sources s on s.id=a.source_id where a.version_id=? order by s.id
            """).param(id).query().listOfRows().forEach(row->sources.computeIfAbsent((String)row.get("criterion_code"),key->new ArrayList<>())
                .add(new Source((String)row.get("title"),(String)row.get("url"))));
        var criteria=new LinkedHashMap<String,Criterion>();
        for (var row:db.sql("""
            select y.code,coalesce(i.description,c.description) definition,y.purpose,y.check_points,
                   y.pass_condition,y.improvement_condition,y.fail_condition
            from yeas_criteria y left join rubric_items i on i.rubric_id=y.rubric_id and i.code=y.assessment_code
            left join checklist_items c on c.rubric_id=y.rubric_id and c.code=y.checklist_code
            where y.version_id=? order by y.code
            """).param(id).query().listOfRows()) {
            String code=(String)row.get("code"),check=(String)row.get("check_points"),pass=(String)row.get("pass_condition");
            String improvement=(String)row.get("improvement_condition"),fail=(String)row.get("fail_condition");
            var grades=new LinkedHashMap<String,String>();
            grades.put("S",pass+"。確認結果を再現でき、改善または別の条件での確認まで説明できる。");
            grades.put("A",pass+"。主な判断理由または確認結果を説明できる。");
            grades.put("B",pass+"。代表例で最低限の条件を確認できる。");
            grades.put("C",improvement+"。重要な確認点に補足が必要。");
            grades.put("D",fail+"。活動や成果の一部は観察できるが、主要な達成条件を満たさない。");
            grades.put("NOT_DONE","「"+check+"」に対応する活動・成果が未実施、未提出、または確認できない。");
            criteria.put(code,new Criterion(code,(String)row.get("definition"),(String)row.get("purpose"),check,
                pass,improvement,fail,Collections.unmodifiableMap(grades),List.copyOf(sources.getOrDefault(code,List.of()))));
        }
        return new Catalog(id,(Boolean)metadata.get("published"),((Number)metadata.get("company_count")).intValue(),criteria);
    }
}
