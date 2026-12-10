package com.das.analysis;

import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.function.Predicate;
import java.util.zip.ZipFile;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

@Component
class GithubArchive {
    private static final int ARCHIVE_LIMIT=16*1024*1024;
    private static final int CONTENT_LIMIT=24*1024*1024;
    private static final int FILE_LIMIT=256*1024;
    private static final int ENTRY_LIMIT=6_000;

    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    record ArchivedFile(long size,byte[] content) {}
    record Snapshot(String commit,Map<String,ArchivedFile> files,boolean partial) {}

    Optional<Snapshot> load(GithubClient.Repo repo,String ref,Predicate<String> selected) {
        URI uri=UriComponentsBuilder.fromUriString("https://codeload.github.com")
            .pathSegment(repo.owner(),repo.name(),"zip",ref).build().encode().toUri();
        var request=HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30))
            .header("User-Agent","DAS-Assessment").GET().build();
        Path archive=null;
        try {
            var response=http.send(request,HttpResponse.BodyHandlers.ofInputStream());
            try (var body=response.body()) {
                if (response.statusCode()!=200 || response.headers().firstValueAsLong("Content-Length").orElse(0)>ARCHIVE_LIMIT) {
                    return Optional.empty();
                }
                byte[] bytes=body.readNBytes(ARCHIVE_LIMIT+1);
                if (bytes.length>ARCHIVE_LIMIT) return Optional.empty();
                archive=Files.createTempFile("das-source-",".zip");
                Files.write(archive,bytes);
            }
            try (var zip=new ZipFile(archive.toFile())) {
                String commit=Objects.toString(zip.getComment(),"").strip();
                if (!commit.matches("[a-f0-9]{40,64}") || ref.matches("[a-f0-9]{40,64}") && !ref.equals(commit)) return Optional.empty();
                return Optional.of(read(zip,selected,commit));
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("ソースの取得を中断しました。");
        } catch (IOException unavailable) {
            return Optional.empty();
        } finally {
            if (archive!=null) try { Files.deleteIfExists(archive); } catch (IOException ignored) {}
        }
    }

    private Snapshot read(ZipFile zip,Predicate<String> selected,String commit) throws IOException {
        var files=new LinkedHashMap<String,ArchivedFile>();
        var entries=zip.entries();
        int total=0;
        boolean partial=false;
        String root=null;
        while(entries.hasMoreElements()) {
            var entry=entries.nextElement();
            if (entry.isDirectory()) continue;
            int slash=entry.getName().indexOf('/');
            if (slash<=0 || entry.getName().indexOf('\\')>=0) throw new IOException("Unexpected ZIP path");
            String prefix=entry.getName().substring(0,slash);
            if (root==null) root=prefix;
            String path=entry.getName().substring(slash+1);
            if (!root.equals(prefix) || Arrays.asList(path.split("/")).contains("..") || path.isBlank() || files.containsKey(path)) {
                throw new IOException("Unexpected ZIP path");
            }
            if (files.size()==ENTRY_LIMIT) { partial=true; break; }
            long size=entry.getSize();
            byte[] content=null;
            if (selected.test(path)) {
                if (size<0 || size>FILE_LIMIT || total+size>CONTENT_LIMIT) {
                    partial=true;
                } else {
                    try (var in=zip.getInputStream(entry)) { content=in.readNBytes((int)size+1); }
                    if (content.length!=size) throw new IOException("Unexpected ZIP size");
                    total+=content.length;
                }
            }
            files.put(path,new ArchivedFile(size,content));
        }
        return new Snapshot(commit,files,partial);
    }
}
