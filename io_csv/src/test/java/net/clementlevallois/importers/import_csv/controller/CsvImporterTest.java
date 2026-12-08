package net.clementlevallois.importers.import_csv.controller;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CsvImporterTest {

    private final CsvImporter importer = new CsvImporter();

    @Test
    void includesFirstRowWithEitherHeaderSetting() {
        for (boolean hasHeaders : new boolean[]{true, false}) {
            assertEquals(lines("I269"), extract("I062,I269,I030", 1, hasHeaders));
            assertEquals(lines("name", "a,b", "", "last"), extract(
                    "id,name\n1,\"a,b\"\n2,\n3\n4,last", 1, hasHeaders));
        }
    }

    @Test
    void skipsMissingColumnsAndEmptyInput() {
        assertEquals("", extract("a,b", 2, false));
        assertEquals("", extract("a,b", -1, true));
        assertEquals("", extract("", 0, true));
    }

    private String extract(String csv, int column, boolean hasHeaders) {
        return importer.importCsvFileToSimpleLines(csv.getBytes(StandardCharsets.UTF_8), column, hasHeaders);
    }

    private String lines(String... values) {
        return String.join(System.lineSeparator(), values) + System.lineSeparator();
    }
}
