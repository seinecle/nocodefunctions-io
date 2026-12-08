/*
 * Copyright Clement Levallois 2021-2023
 * SPDX-License-Identifier: MIT
 */
package net.clementlevallois.importers.import_pdf.tests;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import net.clementlevallois.importers.import_pdf.controller.PdfImporter;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PdfImporterTest {

    @Test
    void exportsTwoPagesAsPlainLinesOrWithPageMarkers() throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (PDDocument document = new PDDocument()) {
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (String line : new String[]{"First page", "Second page"}) {
                PDPage page = new PDPage();
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    content.beginText();
                    content.setFont(font, 12);
                    content.newLineAtOffset(50, 700);
                    content.showText(line);
                    content.endText();
                }
            }
            document.save(output);
        }

        byte[] pdf = output.toByteArray();
        PdfImporter importer = new PdfImporter();
        assertEquals("First page\nSecond page\n", importer.importPdfFileToSimpleLines(new ByteArrayInputStream(pdf)));
        assertEquals("First page\n\n---PAGE_BREAK---\nSecond page\n",
                importer.importPdfFileToTextWithPageBreaks(new ByteArrayInputStream(pdf)));
    }
}
