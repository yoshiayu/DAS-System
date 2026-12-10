package com.das.analysis;

import static com.das.ApiErrors.invalid;
import java.time.*;
import java.util.*;

record SyncPeriod(LocalDate from,LocalDate to) {
    private static final ZoneId ZONE=ZoneId.of("Asia/Tokyo");

    SyncPeriod {
        if (from!=null && to!=null && to.isBefore(from)) throw invalid("同期終了日は開始日以降にしてください。");
        if (from!=null && (from.getYear()<1970 || from.getYear()>2100) ||
            to!=null && (to.getYear()<1970 || to.getYear()>2100)) throw invalid("同期日は1970～2100年で指定してください。");
    }

    Map<String,Object> parameters() {
        var values=new HashMap<String,Object>();
        if (from!=null) values.put("from",from.toString());
        if (to!=null) values.put("to",to.toString());
        return values;
    }

    Map<String,String> commits(String ref) {
        var values=new HashMap<String,String>();
        values.put("sha",ref);
        if (from!=null) values.put("since",start().toString());
        if (to!=null) values.put("until",end().minusSeconds(1).toString());
        return values;
    }

    Map<String,String> workflows() {
        if (from==null && to==null) return Map.of();
        if (from==null) return Map.of("created","<"+end());
        if (to==null) return Map.of("created",">="+start());
        return Map.of("created",start()+".."+end().minusSeconds(1));
    }

    boolean includes(String value) {
        if (from==null && to==null) return true;
        if (value.isEmpty()) return false;
        Instant timestamp=Instant.parse(value);
        return (from==null || !timestamp.isBefore(start())) && (to==null || timestamp.isBefore(end()));
    }

    private Instant start() { return from.atStartOfDay(ZONE).toInstant(); }
    private Instant end() { return to.plusDays(1).atStartOfDay(ZONE).toInstant(); }
}
