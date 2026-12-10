package com.das.analysis;

import java.io.StringReader;
import java.util.*;
import javax.xml.stream.*;

final class TestArtifacts {
    private TestArtifacts() {}

    static boolean matches(String path) {
        String name=path.substring(path.lastIndexOf('/')+1);
        return name.equals("jacoco.xml") || name.startsWith("TEST-") && name.endsWith(".xml")
            || name.matches("(?i)(?:junit|test-results?|surefire-report)(?:[-_].+)?\\.xml");
    }

    static Map<String,Object> read(String path,String source) {
        var factory=XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD,false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES,false);
        try {
            var xml=factory.createXMLStreamReader(new StringReader(source));
            try {
                var result=new LinkedHashMap<String,Object>();
                result.put("path",path);
                int depth=0;
                boolean jacoco=false;
                boolean aggregate=false;
                int tests=0,failures=0,errors=0,skipped=0;
                var coverage=new TreeMap<String,Map<String,Integer>>();
                while(xml.hasNext()) {
                    int event=xml.next();
                    if (event==XMLStreamConstants.END_ELEMENT) depth--;
                    if (event!=XMLStreamConstants.START_ELEMENT) continue;
                    depth++;
                    String tag=xml.getLocalName();
                    if (depth==1) {
                        jacoco=tag.equals("report");
                        aggregate=tag.equals("testsuites") && xml.getAttributeValue(null,"tests")!=null;
                        if (!jacoco && !tag.equals("testsuite") && !tag.equals("testsuites")) {
                            throw new XMLStreamException("テスト結果の形式と一致しません。");
                        }
                    }
                    if (jacoco && depth==2 && tag.equals("counter")) {
                        String kind=xml.getAttributeValue(null,"type");
                        if (kind!=null) coverage.put(kind,Map.of("covered",number(xml,"covered"),"missed",number(xml,"missed")));
                    }
                    if (depth==1 && aggregate || tag.equals("testsuite") && (depth==1 || depth==2 && !aggregate)) {
                        tests+=number(xml,"tests");
                        failures+=number(xml,"failures");
                        errors+=number(xml,"errors");
                        skipped+=number(xml,"skipped");
                    }
                }
                result.put("type",jacoco?"JACOCO":"JUNIT_XML");
                if (jacoco) result.put("counters",coverage);
                else {
                    result.put("tests",tests);
                    result.put("passed",Math.max(0,tests-failures-errors-skipped));
                    result.put("failures",failures);
                    result.put("errors",errors);
                    result.put("skipped",skipped);
                }
                return result;
            } finally { xml.close(); }
        } catch(XMLStreamException | IllegalArgumentException invalid) {
            return Map.of("path",path,"type","UNREADABLE");
        }
    }

    private static int number(XMLStreamReader xml,String attribute) {
        String value=xml.getAttributeValue(null,attribute);
        return value==null?0:Math.max(0,Integer.parseInt(value));
    }
}
