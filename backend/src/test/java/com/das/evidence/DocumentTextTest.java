package com.das.evidence;

import static org.junit.jupiter.api.Assertions.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;

class DocumentTextTest {
    @Test
    void boundsTextExtractionAndDisablesUnsupportedSources() throws Exception {
        var text=DocumentText.read("requirements.txt","機能要件".repeat(4000).getBytes(StandardCharsets.UTF_8));
        assertTrue(text.truncated());
        assertEquals(12000,text.text().length());
        assertEquals("UNSUPPORTED",DocumentText.read("image.png",new byte[0]).status());
        assertEquals("NO_ATTACHMENT",DocumentText.read(null,null).status());
    }

    @Test
    void extractsTextFromAPdfAndWordDocument() throws Exception {
        try (var bytes=new ByteArrayOutputStream();var pdf=new PDDocument()) {
            var page=new PDPage();
            pdf.addPage(page);
            try (var stream=new PDPageContentStream(pdf,page)) {
                stream.beginText();
                stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA),12);
                stream.newLineAtOffset(100,700);
                stream.showText("Function requirements");
                stream.endText();
            }
            pdf.save(bytes);
            assertEquals("Function requirements",DocumentText.read("notes.pdf",bytes.toByteArray()).text());
        }
        try (var bytes=new ByteArrayOutputStream();var word=new XWPFDocument()) {
            word.createParagraph().createRun().setText("非機能要件");
            word.write(bytes);
            assertEquals("非機能要件",DocumentText.read("notes.docx",bytes.toByteArray()).text());
        }
    }
}
