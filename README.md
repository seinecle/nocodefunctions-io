# File import and export libraries

The [I/O parent POM](pom.xml) builds eight modules. Callers pass files, bytes or text to the format-specific Java API.

| Module | Input and result |
|---|---|
| [io_model](io_model/) | `SheetModel` groups `CellRecord` values by row and column. Use `getCellRecord(rowIndex, colIndex)` to look up a cell. |
| [io_csv](io_csv/) | `CsvImporter.importCsvFile` reads bytes into sheets. `importCsvFileToSimpleLines` returns one selected column as text. |
| [io_txt](io_txt/) | `TxtImporter.importSimpleLinesInTextFile` decodes bytes, cleans each line and returns newline-separated text. |
| [io_json](io_json/) | `JsonImporter.importJsonFileToSimpleLines(bytes, jsonKey)` traverses objects and arrays to extract matching values as lines. A JSON parsing error returns the string `"{}"`. |
| [io_xlsx](io_xlsx/) | `ExcelReader` lists worksheet names, extracts a column or reads sheets. `ExcelSaver` returns workbook bytes for outputs including Umigon results and topic assignments. |
| [io_pdf](io_pdf/) | `PdfImporter` reads text from a stream. `PdfExtractorByRegion` returns a sheet for a selected region. `PdfToPngConverter.convertPdfFileToPngs` returns PNG byte arrays. |
| [io_html](io_html/) | `HtmlImporter` fetches page text and links. `SimpleWebCrawler` crawls a domain. `WikipediaClient` queries Wikipedia. |
| [io_gexf](io_gexf/) | `GetNamesOfNodeAttributes.returnNamesOfNodeAttributes()` returns JSON mapping column indexes (as strings) to node attribute titles. |

For a CSV change, run `mvn -pl :io_csv -am clean test` from the repository root. The column API uses zero-based indexes and includes the first row for either value of `hasHeaders`. It skips rows missing that column. The sheet API keeps row and column coordinates for the caller.

The XLSX column readers skip the first encountered row when `hasHeaders` is true. The all-columns JSON keeps its zero-based row keys, so the first data row after a header has key `"1"`. The sheet-model reader stores each cell once, including header cells.

`JsonImporter.appendToPersistedJsonArray` serializes appends to each destination and replaces the array atomically. An invalid existing array causes an error and retains its original contents. Writers share a hidden sibling `.append.lock` file for the lifetime of the job directory. The destination filesystem must support file locking and atomic moves within the directory.

The PDF importer has separate calls for continuous text and text with page markers. The PDF test builds a two-page document in memory and checks both outputs. Wikipedia client tests use a loopback HTTP fixture to exercise request construction, JSON parsing and cache behavior.

## Application boundary

The adjacent [NocodeImportWebServices](NocodeImportWebServices/) directory contains a Javalin adapter outside the I/O reactor. The nocodefunctions application builds its own copy of this adapter. Change serving behavior in the source the application builds. Format parsing and its tests belong in the library. Wikipedia and crawling are outbound data access performed by `io_html`.

# License

[MIT License](LICENSE).

# Author

[Clement Levallois](https://ioc.exchange/@seinecle)
