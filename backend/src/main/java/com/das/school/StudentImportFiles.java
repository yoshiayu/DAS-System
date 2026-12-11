package com.das.school;

import static com.das.ApiErrors.invalid;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import jakarta.validation.constraints.*;
import com.das.spreadsheet.ExcelRows;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.DuplicateHeaderMode;
import org.springframework.web.multipart.MultipartFile;

final class StudentImportFiles {
    static final int MAX_ROWS=500;
    static final Map<String,List<String>> COLUMNS=Map.of(
        "studentNumber",List.of("学籍番号","学生番号","studentNumber"),
        "name",List.of("氏名","名前","学生名","学生","name"),
        "githubLogin",List.of("GitHubユーザー名","GitHub","GitHubアカウント","githubLogin"),
        "yearLevel",List.of("学年","yearLevel"),"githubUserId",List.of("GitHubユーザーID","githubUserId"),
        "commitEmail",List.of("Commitメールアドレス","commitEmail"),"responsibility",List.of("担当機能","responsibility"),
        "notes",List.of("備考","notes"));

    record Row(@Positive int line,@Size(max=100) String sheet,@NotNull @Size(max=8) Map<String,String> values,
               boolean uncertainNumber,boolean wrongColumnCount) {
        String location() { return (sheet==null || sheet.isEmpty()?"":sheet+" ")+line+"行目"; }
        String value(String column) { return clean(values.get(column)); }
    }

    private StudentImportFiles() {}

    static List<Row> excel(MultipartFile file) {
        var rows=ExcelRows.read(file,COLUMNS,Set.of("studentNumber"),"学生");
        limit(rows.size());
        return rows.stream().map(row->new Row(row.number(),row.sheet(),row.values(),
            row.uncertainNumbers().contains("studentNumber"),false)).toList();
    }

    static List<Row> csv(MultipartFile file) {
        String filename=Objects.toString(file.getOriginalFilename(),"").toLowerCase(Locale.ROOT);
        if (!filename.endsWith(".csv") || file.isEmpty() || file.getSize()>2*1024*1024) {
            throw invalid("UTF-8のCSVを2 MB以内で指定してください。");
        }
        try {
            String source=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(file.getBytes())).toString().replaceFirst("^\ufeff","");
            var format=CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true)
                .setDuplicateHeaderMode(DuplicateHeaderMode.DISALLOW).get();
            try (var csv=format.parse(new java.io.StringReader(source))) {
                var header=csv.getHeaderMap();
                var columns=new HashMap<String,Integer>();
                COLUMNS.forEach((field,aliases)->{
                    for (String alias:aliases) {
                        var matched=header.entrySet().stream().filter(entry->ExcelRows.key(entry.getKey()).equals(ExcelRows.key(alias)))
                            .findFirst();
                        if (matched.isPresent()) {
                            columns.put(field,matched.get().getValue());
                            break;
                        }
                    }
                });
                if (!columns.containsKey("studentNumber")) throw invalid("CSVの1行目に「学籍番号」の列を追加してください。");
                var rows=new ArrayList<Row>();
                int line=1;
                int consumed=0;
                for (var record:csv) {
                    // Commons CSV positions the record before any skipped empty lines.
                    while (consumed<record.getCharacterPosition() || consumed<source.length() &&
                           (source.charAt(consumed)=='\r' || source.charAt(consumed)=='\n')) {
                        char character=source.charAt(consumed++);
                        if (character=='\n' || character=='\r' && (consumed==source.length() || source.charAt(consumed)!='\n')) line++;
                    }
                    var values=new HashMap<String,String>();
                    columns.forEach((field,index)->{
                        if (index<record.size()) values.put(field,record.get(index));
                    });
                    rows.add(new Row(line,"",Map.copyOf(values),false,!record.isConsistent()));
                    limit(rows.size());
                }
                if (rows.isEmpty()) throw invalid("CSVに読み込める学生がいません。2行目から入力してください。");
                return List.copyOf(rows);
            }
        } catch(IOException | UncheckedIOException | IllegalArgumentException failure) {
            throw invalid("CSV形式が正しくありません。文字コード（UTF-8）、列見出し、引用符を確認してください。");
        }
    }

    static String clean(String value) {
        if (value==null) return null;
        String stripped=value.replaceAll("(?U)^[\\p{Z}\\s]+|[\\p{Z}\\s]+$","");
        return stripped.isEmpty()?null:stripped;
    }

    static List<Row> pasted(String text) {
        var lines=text.split("\\R",-1);
        var rows=new ArrayList<Row>();
        for (int index=0;index<lines.length;index++) {
            if (clean(lines[index])==null) continue;
            String[] cells=lines[index].split("\\t",-1);
            var values=new HashMap<String,String>();
            values.put("studentNumber",cells[0]);
            if (cells.length>1) values.put("name",cells[1]);
            if (cells.length>2) values.put("githubLogin",cells[2]);
            rows.add(new Row(index+1,"貼り付け",Map.copyOf(values),false,cells.length>3));
            limit(rows.size());
        }
        if (rows.isEmpty()) throw invalid("読み込める学生がいません。");
        return List.copyOf(rows);
    }

    private static void limit(int count) {
        if (count>MAX_ROWS) throw invalid("1回で取り込める学生は500名までです。");
    }
}
