package com.axity.testmanagement.service.management;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import com.axity.testmanagement.commons.management.ManagementFailure;

class CaseWorkbookTest {
  private final CaseWorkbook reader = new CaseWorkbook();

  @Test void templateHasExactHeaders() throws Exception {
    try (var wb = new XSSFWorkbook(new ByteArrayInputStream(reader.template()))) {
      assertEquals(1, wb.getNumberOfSheets());
      assertEquals("Cases", wb.getSheetName(0));
      for (int c = 0; c < 4; c++) assertEquals(CaseWorkbook.HEADERS.get(c), wb.getSheetAt(0).getRow(0).getCell(c).getStringCellValue());
    }
  }

  @Test void validMultilineTrimAndCaseSensitive() throws Exception {
    var rows = reader.read(new ByteArrayInputStream(book(new String[][] {
        {" A ", "Title", "First\nSecond", "Expected"}, {"a", "Other", "Step", "Result"}})));
    assertEquals(2, rows.size());
    assertEquals("A", rows.getFirst().definition().code());
    assertEquals("First\nSecond", rows.getFirst().definition().instructions());
  }

  @Test void duplicateAndInvalidRowHaveExactPositions() throws Exception {
    var error = assertThrows(ManagementFailure.class, () -> reader.read(new ByteArrayInputStream(book(new String[][] {
        {"A", "Title", "Step", "Expected"}, {" A ", "", "Step", "Expected"}}))));
    assertEquals(422, error.status());
    assertTrue(error.errors().stream().anyMatch(e -> e.row() == 3 && "DUPLICATE".equals(e.code()) && "caseCode".equals(e.column())));
    assertTrue(error.errors().stream().anyMatch(e -> e.row() == 3 && "title".equals(e.column())));
  }

  @Test void formulasNotEvaluated() throws Exception {
    byte[] bytes;
    try (var wb = new XSSFWorkbook(new ByteArrayInputStream(book(new String[][] {{"A", "Title", "Step", "Result"}})));
         var out = new ByteArrayOutputStream()) {
      wb.getSheetAt(0).getRow(1).getCell(2).setCellFormula("1+1");
      wb.write(out); bytes = out.toByteArray();
    }
    var error = assertThrows(ManagementFailure.class, () -> reader.read(new ByteArrayInputStream(bytes)));
    assertEquals(422, error.status());
    assertTrue(error.errors().stream().anyMatch(e -> e.row() == 2 && "instructions".equals(e.column()) && "CELL_TYPE".equals(e.code())));
  }

  @Test void invalidHeadersAndEmptyTemplateRejected() throws Exception {
    var error = assertThrows(ManagementFailure.class, () -> reader.read(new ByteArrayInputStream(reader.template())));
    assertEquals(422, error.status());
    byte[] bytes;
    try (var wb = new XSSFWorkbook(new ByteArrayInputStream(reader.template())); var out = new ByteArrayOutputStream()) {
      wb.getSheetAt(0).getRow(0).getCell(0).setCellValue("code"); wb.write(out); bytes = out.toByteArray();
    }
    var header = assertThrows(ManagementFailure.class, () -> reader.read(new ByteArrayInputStream(bytes)));
    assertTrue(header.errors().stream().anyMatch(e -> e.row() == 1 && "HEADER".equals(e.code())));
  }

  @Test void rowAndErrorLimits() throws Exception {
    var values = new String[1001][4];
    for (int r = 0; r < values.length; r++) values[r] = new String[] {"C" + r, "", "Step", "Expected"};
    var error = assertThrows(ManagementFailure.class, () -> reader.read(new ByteArrayInputStream(book(values))));
    assertEquals(422, error.status());
    assertEquals(100, error.errors().size());
    assertTrue(error.errors().stream().anyMatch(e -> "ROWS".equals(e.code()) && e.row() == 1002));
  }

  @Test void byteLimitAndActualType() {
    assertEquals(413, assertThrows(ManagementFailure.class, () -> reader.read(new ByteArrayInputStream(new byte[CaseWorkbook.MAX_BYTES + 1]))).status());
    assertEquals(415, assertThrows(ManagementFailure.class, () -> reader.read(new ByteArrayInputStream("not xlsx".getBytes(StandardCharsets.UTF_8)))).status());
  }

  @Test void malformedXmlDtdExternalAndMacrosRejected() throws Exception {
    for (String xml : new String[] {"<broken>", "<!DOCTYPE a [<!ENTITY x SYSTEM 'file:///not-read'>]><a>&x;</a>",
        "<Relationship TargetMode=\"External\"/>", "<Override ContentType=\"application/vnd.ms-excel.sheet.macroEnabled.main+xml\"/>"}) {
      assertEquals(415, assertThrows(ManagementFailure.class, () -> reader.read(new ByteArrayInputStream(zip("x.xml", xml.getBytes(StandardCharsets.UTF_8))))).status());
    }
  }

  @Test void expandedEntryAndEntryCountLimits() throws Exception {
    assertEquals(415, assertThrows(ManagementFailure.class, () -> reader.read(new ByteArrayInputStream(zip("xl/huge.xml", new byte[10 * 1024 * 1024 + 1])))).status());
    byte[] bytes;
    try (var out = new ByteArrayOutputStream(); var zip = new ZipOutputStream(out)) {
      for (int i = 0; i < 1001; i++) { zip.putNextEntry(new ZipEntry("e" + i)); zip.closeEntry(); }
      zip.finish(); bytes = out.toByteArray();
    }
    assertEquals(415, assertThrows(ManagementFailure.class, () -> reader.read(new ByteArrayInputStream(bytes))).status());
  }

  @Test void xmlDepthLimitAndUnexpectedColumns() throws Exception {
    String xml = "<a>".repeat(129) + "</a>".repeat(129);
    assertEquals(415, assertThrows(ManagementFailure.class, () -> reader.read(new ByteArrayInputStream(zip("x.xml", xml.getBytes(StandardCharsets.UTF_8))))).status());
    byte[] extra;
    try (var wb = new XSSFWorkbook(new ByteArrayInputStream(book(new String[][] {{"A", "Title", "Step", "Result"}}))); var out = new ByteArrayOutputStream()) {
      wb.getSheetAt(0).getRow(1).createCell(4).setCellValue("Extra"); wb.write(out); extra = out.toByteArray();
    }
    var failure = assertThrows(ManagementFailure.class, () -> reader.read(new ByteArrayInputStream(extra)));
    assertEquals(422, failure.status());
    assertTrue(failure.errors().stream().anyMatch(e -> "COLUMN".equals(e.code()) && e.row() == 2));
  }

  public static byte[] book(String[][] values) throws IOException {
    try (var wb = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
      var sheet = wb.createSheet("Cases");
      var header = sheet.createRow(0);
      for (int c = 0; c < 4; c++) header.createCell(c).setCellValue(CaseWorkbook.HEADERS.get(c));
      for (int r = 0; r < values.length; r++) {
        var row = sheet.createRow(r + 1);
        for (int c = 0; c < 4; c++) row.createCell(c).setCellValue(values[r][c]);
      }
      wb.write(out); return out.toByteArray();
    }
  }

  private static byte[] zip(String name, byte[] content) throws IOException {
    try (var out = new ByteArrayOutputStream(); var zip = new ZipOutputStream(out)) {
      zip.putNextEntry(new ZipEntry(name)); zip.write(content); zip.closeEntry(); zip.finish(); return out.toByteArray();
    }
  }
}
