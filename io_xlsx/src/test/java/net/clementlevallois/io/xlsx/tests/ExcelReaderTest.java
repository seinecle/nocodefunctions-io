package net.clementlevallois.io.xlsx.tests;

import java.io.ByteArrayOutputStream;
import java.util.List;
import net.clementlevallois.io.xlsx.ExcelReader;
import net.clementlevallois.importers.model.CellRecord;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ExcelReaderTest {
    @Test
    void headerIsSkippedOnceAndStoredOnce() throws Exception {
        byte[] bytes;
        try (var book = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var sheet = book.createSheet("Demo");
            sheet.createRow(0).createCell(0).setCellValue("Header");
            sheet.createRow(1).createCell(0).setCellValue("Alpha");
            sheet.createRow(2).createCell(0).setCellValue("Beta");
            book.write(output);
            bytes = output.toByteArray();
        }
        assertEquals(List.of("Alpha", "Beta"),
                ExcelReader.readExcelFileToLinesInOneColumn(bytes, "Demo", 0, true).lines().toList());
        assertEquals(List.of("Header", "Alpha", "Beta"),
                ExcelReader.readExcelFileToLinesInOneColumn(bytes, "Demo", 0, false).lines().toList());
        var data = ExcelReader.readExcelFileToLinesForAllColumns(bytes, "Demo", true);
        assertEquals(2, data.size());
        assertEquals("Alpha", data.getJsonArray("1").getString(0));
        assertEquals("Beta", data.getJsonArray("2").getString(0));
        assertEquals("Header", ExcelReader.readExcelFileToLinesForAllColumns(bytes, "Demo", false)
                .getJsonArray("0").getString(0));
        var sheet = ExcelReader.readExcelFileToSheets(bytes).get(0);
        assertEquals(List.of("Header", "Alpha", "Beta"),
                sheet.getCellRecords().stream().map(CellRecord::getRawValue).toList());
        assertEquals(1, sheet.getRowIndexToCellRecords().get(0).size());
    }
}
