package com.axity.testmanagement.service.management;

import java.io.*;
import java.util.*;
import java.util.zip.*;
import javax.xml.XMLConstants;
import javax.xml.parsers.*;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;
import com.axity.testmanagement.commons.management.*;
import com.axity.testmanagement.commons.management.Definition.Kind;
import com.axity.testmanagement.commons.management.ManagementFailure.InputError;

/** Bounded OOXML reader. No filesystem extraction, formula evaluation or external access. */
@Component
public class CaseWorkbook {
  public static final int MAX_BYTES = 5 * 1024 * 1024;
  public static final int MAX_ROWS = 1000;
  public static final int MAX_ERRORS = 100;
  private static final long MAX_EXPANDED = 50L * 1024 * 1024;
  private static final int MAX_ENTRY = 10 * 1024 * 1024;
  public static final List<String> HEADERS = List.of("caseCode", "title", "instructions", "expectedText");
  static {
    // One process-wide policy, never relaxed/toggled while serving requests.
    ZipSecureFile.setMinInflateRatio(0.01);
    ZipSecureFile.setMaxEntrySize(MAX_ENTRY);
    ZipSecureFile.setMaxTextSize(MAX_ENTRY);
  }

  public record CaseRow(int row, Definition definition) { }

  public List<CaseRow> read(InputStream input) throws IOException {
    byte[] bytes = input.readNBytes(MAX_BYTES + 1);
    if (bytes.length > MAX_BYTES) throw new ManagementFailure(413, "Workbook exceeds 5 MiB.");
    preflight(bytes);
    try (OPCPackage pkg = OPCPackage.open(new ByteArrayInputStream(bytes));
         XSSFWorkbook workbook = new XSSFWorkbook(pkg)) {
      if (workbook.isMacroEnabled() || !workbook.getExternalLinksTable().isEmpty()) throw format();
      if (workbook.getNumberOfSheets() != 1 || !"Cases".equals(workbook.getSheetName(0))) {
        throw invalid(List.of(error(1, null, "SHEET", "Exactly one sheet named Cases is required.")));
      }
      Sheet sheet = workbook.getSheetAt(0);
      var errors = new ArrayList<InputError>();
      Row header = sheet.getRow(0);
      if (header == null || header.getLastCellNum() != HEADERS.size()) {
        errors.add(error(1, null, "HEADER", "Exactly four headers are required."));
      } else {
        for (int i = 0; i < HEADERS.size(); i++) {
          Cell cell = header.getCell(i);
          if (cell == null || cell.getCellType() != CellType.STRING || !HEADERS.get(i).equals(cell.getStringCellValue())) {
            errors.add(error(1, HEADERS.get(i), "HEADER", "Header must match the template exactly."));
          }
        }
      }
      if (sheet.getLastRowNum() > MAX_ROWS) errors.add(error(MAX_ROWS + 2, null, "ROWS", "At most 1000 data rows are accepted."));
      var rows = new ArrayList<CaseRow>();
      var codes = new HashSet<String>();
      int last = Math.min(sheet.getLastRowNum(), MAX_ROWS);
      for (int r = 1; r <= last && errors.size() < MAX_ERRORS; r++) {
        Row row = sheet.getRow(r);
        if (row != null && row.getLastCellNum() > 4) add(errors, error(r + 1, null, "COLUMN", "Extra columns are not accepted."));
        var values = new String[4];
        for (int c = 0; c < 4; c++) {
          Cell cell = row == null ? null : row.getCell(c);
          if (cell == null || cell.getCellType() == CellType.BLANK) values[c] = "";
          else if (cell.getCellType() != CellType.STRING) {
            values[c] = "";
            add(errors, error(r + 1, HEADERS.get(c), "CELL_TYPE", "Only literal text cells are accepted; no formulas."));
          } else values[c] = cell.getStringCellValue();
        }
        var definition = new Definition(values[0], null, null, values[1], values[2], values[3]);
        for (InputError e : definition.errors(Kind.CASE, "Cases", r + 1)) {
          add(errors, new InputError(e.sheet(), e.row(), "code".equals(e.column()) ? "caseCode" : e.column(), e.code(), e.message()));
        }
        if (!codes.add(definition.code())) add(errors, error(r + 1, "caseCode", "DUPLICATE", "Duplicate code within workbook."));
        rows.add(new CaseRow(r + 1, definition));
      }
      if (rows.isEmpty()) add(errors, error(2, null, "EMPTY", "At least one case is required."));
      if (!errors.isEmpty()) throw invalid(errors);
      return List.copyOf(rows);
    } catch (ManagementFailure e) {
      throw e;
    } catch (org.apache.poi.openxml4j.exceptions.InvalidFormatException | IOException | RuntimeException e) {
      // Parsing boundary: deliberately do not expose parser internals or uploaded text.
      throw format();
    }
  }

  public byte[] template() throws IOException {
    try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
      var row = workbook.createSheet("Cases").createRow(0);
      for (int i = 0; i < HEADERS.size(); i++) row.createCell(i).setCellValue(HEADERS.get(i));
      workbook.write(output);
      return output.toByteArray();
    }
  }

  private void preflight(byte[] bytes) {
    if (bytes.length < 4 || bytes[0] != 'P' || bytes[1] != 'K' || bytes[2] != 3 || bytes[3] != 4) throw format();
    long total = 0;
    int entries = 0;
    Set<String> names = new HashSet<>();
    try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
      ZipEntry entry;
      while ((entry = zip.getNextEntry()) != null) {
        String name = entry.getName();
        String lower = name.toLowerCase(Locale.ROOT);
        if (++entries > 1000 || !names.add(name) || entry.getSize() > MAX_ENTRY || name.contains("..")
            || name.startsWith("/") || name.contains("\\") || lower.contains("vbaproject")
            || lower.contains("externallink") || lower.endsWith(".bin")) throw format();
        var output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        int expanded = 0;
        while ((read = zip.read(buffer)) != -1) {
          expanded += read;
          total += read;
          if (expanded > MAX_ENTRY || total > MAX_EXPANDED) throw format();
          if (lower.endsWith(".xml") || lower.endsWith(".rels")) output.write(buffer, 0, read);
        }
        if (entry.getCompressedSize() > 0 && expanded > 1024 && (double) entry.getCompressedSize() / expanded < .01) throw format();
        if (lower.endsWith(".xml") || lower.endsWith(".rels")) validateXml(output.toByteArray());
      }
      if (!names.contains("[Content_Types].xml") || !names.contains("xl/workbook.xml")) throw format();
    } catch (IOException e) {
      throw format();
    }
  }

  private void validateXml(byte[] xml) {
    try {
      SAXParserFactory factory = SAXParserFactory.newInstance();
      factory.setNamespaceAware(true);
      factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
      factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
      var parser = factory.newSAXParser();
      parser.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
      parser.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
      parser.parse(new ByteArrayInputStream(xml), new DefaultHandler() {
        private int elements;
        private int depth;
        private int text;
        @Override public void startElement(String uri, String local, String name, Attributes attrs) throws SAXException {
          if (++elements > 100_000 || ++depth > 128 || attrs.getLength() > 100) throw new SAXException("XML complexity limit");
          for (int i = 0; i < attrs.getLength(); i++) {
            String value = attrs.getValue(i).toLowerCase(Locale.ROOT);
            if (("TargetMode".equals(attrs.getLocalName(i)) && "external".equals(value))
                || value.contains("macroenabled") || value.contains("vbaproject")) throw new SAXException("Unsupported OOXML");
          }
        }
        @Override public void endElement(String uri, String local, String name) { depth--; }
        @Override public void characters(char[] chars, int start, int length) throws SAXException {
          text += length;
          if (text > MAX_ENTRY) throw new SAXException("XML character limit");
        }
        @Override public void fatalError(SAXParseException e) throws SAXException { throw e; }
        @Override public void error(SAXParseException e) throws SAXException { throw e; }
      });
    } catch (ParserConfigurationException | SAXException | IOException e) {
      throw format();
    }
  }

  public static InputError error(int row, String column, String code, String message) {
    return new InputError("Cases", row, column, code, message);
  }
  private static void add(List<InputError> errors, InputError error) { if (errors.size() < MAX_ERRORS) errors.add(error); }
  public static ManagementFailure invalid(List<InputError> errors) { return new ManagementFailure(422, "Workbook rejected; no cases imported.", errors); }
  private static ManagementFailure format() { return new ManagementFailure(415, "A safe, unencrypted .xlsx workbook is required."); }
}
