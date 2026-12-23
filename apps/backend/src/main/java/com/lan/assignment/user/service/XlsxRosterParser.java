package com.lan.assignment.user.service;

import com.lan.assignment.common.error.ApiException;
import org.springframework.http.HttpStatus;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Bo doc tep Excel .xlsx (Office Open XML) thuan Java 25, 0 thu vien ngoai, chong XXE & Zip Bomb.
 * Ho tro:
 *  - xl/sharedStrings.xml (shared strings & rich-text runs, bo qua phonetic <rPh>)
 *  - xl/workbook.xml + xl/_rels/workbook.xml.rels (chon dung sheet dau tien)
 *  - O so (numeric / scientific notation cho MSSV 10 chu so), inlineStr, formula str
 *  - Tu dong nhan dien dong tieu de (STT | MSSV | Ho lot | Ten | Lop | Ngay sinh | Email)
 *    de chi trich xuat dung cot MSSV, Ho ten va Email, bo qua cac cot phu cua bang Excel truong hoc.
 */
public final class XlsxRosterParser {

    private static final int MAX_ZIP_ENTRIES = 200;
    private static final int MAX_ENTRY_UNCOMPRESSED_BYTES = 16 * 1024 * 1024; // 16 MiB

    private static final Set<String> CODE_HEADERS = Set.of(
            "mssv", "masv", "ma sv", "mã sv", "mã số sv", "ma so sv",
            "mã sinh viên", "ma sinh vien", "mã số sinh viên", "ma so sinh vien",
            "student code", "studentcode", "student_code", "student id"
    );
    private static final Set<String> FULL_NAME_HEADERS = Set.of(
            "họ tên", "ho ten", "họ và tên", "ho va ten", "họ tên sv", "ho ten sv",
            "họ và tên sinh viên", "tên sinh viên", "fullname", "full name"
    );
    private static final Set<String> LAST_MIDDLE_HEADERS = Set.of(
            "họ", "ho", "họ đệm", "ho dem", "họ lót", "ho lot",
            "họ và tên đệm", "ho va ten dem", "họ và chữ lót", "last name", "lastname"
    );
    private static final Set<String> FIRST_NAME_HEADERS = Set.of(
            "tên", "ten", "tên sv", "ten sv", "first name", "firstname"
    );
    private static final Set<String> EMAIL_HEADERS = Set.of(
            "email", "thư điện tử", "thu dien tu", "e-mail", "mail"
    );

    private XlsxRosterParser() {
    }

    /**
     * Chuyen noi dung nhị phan .xlsx thanh chuoi TSV chuan ("MSSV\tHo va ten[\tEmail]") de dua vao luong import.
     */
    public static String parseXlsxToTsv(InputStream xlsxInputStream) {
        Map<String, byte[]> entries = readZipEntriesSafely(xlsxInputStream);

        List<String> sharedStrings = entries.containsKey("xl/sharedStrings.xml")
                ? parseSharedStrings(entries.get("xl/sharedStrings.xml"))
                : List.of();

        String sheetPath = resolveFirstWorksheetPath(entries);
        byte[] sheetBytes = entries.get(sheetPath);
        if (sheetBytes == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_XLSX",
                    "Tệp Excel (.xlsx) không hợp lệ hoặc không chứa trang tính (worksheet) nào.");
        }

        List<List<String>> grid = parseWorksheetGrid(sheetBytes, sharedStrings);
        return convertGridToNormalizedTsv(grid);
    }

    private static Map<String, byte[]> readZipEntriesSafely(InputStream rawIn) {
        Map<String, byte[]> map = new LinkedHashMap<>();
        try (ZipInputStream zis = new ZipInputStream(rawIn, StandardCharsets.UTF_8)) {
            ZipEntry entry;
            int count = 0;
            byte[] buffer = new byte[8192];
            while ((entry = zis.getNextEntry()) != null) {
                if (++count > MAX_ZIP_ENTRIES) {
                    break;
                }
                if (entry.isDirectory()) {
                    continue;
                }
                String name = normalizeZipPath(entry.getName());
                if (!name.startsWith("xl/")) {
                    continue;
                }
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                int total = 0;
                int n;
                while ((n = zis.read(buffer)) != -1) {
                    total += n;
                    if (total > MAX_ENTRY_UNCOMPRESSED_BYTES) {
                        throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, "XLSX_TOO_LARGE",
                                "Dữ liệu bên trong tệp Excel vượt quá ngưỡng an toàn (16 MiB).");
                    }
                    bos.write(buffer, 0, n);
                }
                map.put(name, bos.toByteArray());
            }
        } catch (ApiException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_XLSX",
                    "Không thể đọc tệp Excel (.xlsx). Vui lòng kiểm tra định dạng tệp.");
        }
        if (map.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_XLSX",
                    "Tệp tải lên không phải định dạng Excel .xlsx hợp lệ.");
        }
        return map;
    }

    private static String resolveFirstWorksheetPath(Map<String, byte[]> entries) {
        try {
            byte[] wbBytes = entries.get("xl/workbook.xml");
            byte[] relsBytes = entries.get("xl/_rels/workbook.xml.rels");
            if (wbBytes != null && relsBytes != null) {
                Document wbDoc = parseXmlSafely(wbBytes);
                NodeList sheets = wbDoc.getElementsByTagNameNS("*", "sheet");
                if (sheets.getLength() == 0) {
                    sheets = wbDoc.getElementsByTagName("sheet");
                }
                String targetRid = null;
                for (int i = 0; i < sheets.getLength(); i++) {
                    Element sheetEl = (Element) sheets.item(i);
                    String state = sheetEl.getAttribute("state");
                    if ("hidden".equalsIgnoreCase(state) || "veryHidden".equalsIgnoreCase(state)) {
                        continue;
                    }
                    String rid = sheetEl.getAttributeNS(
                            "http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id");
                    if (rid == null || rid.isEmpty()) {
                        rid = sheetEl.getAttribute("r:id");
                    }
                    if (rid != null && !rid.isEmpty()) {
                        targetRid = rid;
                        break;
                    }
                }
                if (targetRid != null) {
                    Document relDoc = parseXmlSafely(relsBytes);
                    NodeList rels = relDoc.getElementsByTagNameNS("*", "Relationship");
                    if (rels.getLength() == 0) {
                        rels = relDoc.getElementsByTagName("Relationship");
                    }
                    for (int i = 0; i < rels.getLength(); i++) {
                        Element relEl = (Element) rels.item(i);
                        if (targetRid.equals(relEl.getAttribute("Id"))) {
                            String target = normalizeZipPath(relEl.getAttribute("Target"));
                            String resolved = target.startsWith("xl/") ? target : "xl/" + target;
                            if (entries.containsKey(resolved)) {
                                return resolved;
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // Fallback sang xl/worksheets/sheet1.xml
        }

        if (entries.containsKey("xl/worksheets/sheet1.xml")) {
            return "xl/worksheets/sheet1.xml";
        }
        return entries.keySet().stream()
                .filter(k -> k.startsWith("xl/worksheets/sheet") && k.endsWith(".xml"))
                .sorted()
                .findFirst()
                .orElse("xl/worksheets/sheet1.xml");
    }

    private static List<String> parseSharedStrings(byte[] xmlBytes) {
        Document doc = parseXmlSafely(xmlBytes);
        NodeList siNodes = doc.getElementsByTagNameNS("*", "si");
        if (siNodes.getLength() == 0) {
            siNodes = doc.getElementsByTagName("si");
        }
        List<String> list = new ArrayList<>(siNodes.getLength());
        for (int i = 0; i < siNodes.getLength(); i++) {
            list.add(extractSiText(siNodes.item(i)));
        }
        return list;
    }

    private static String extractSiText(Node container) {
        StringBuilder sb = new StringBuilder();
        collectTextNodesSkippingPhonetic(container, sb);
        return sb.toString();
    }

    private static void collectTextNodesSkippingPhonetic(Node node, StringBuilder sb) {
        String local = localNameOf(node);
        if ("rPh".equals(local)) {
            return;
        }
        if ("t".equals(local)) {
            String content = node.getTextContent();
            if (content != null) {
                sb.append(content);
            }
            return;
        }
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.ELEMENT_NODE) {
                collectTextNodesSkippingPhonetic(child, sb);
            }
        }
    }

    private static List<List<String>> parseWorksheetGrid(byte[] xmlBytes, List<String> sharedStrings) {
        Document doc = parseXmlSafely(xmlBytes);
        NodeList rowNodes = doc.getElementsByTagNameNS("*", "row");
        if (rowNodes.getLength() == 0) {
            rowNodes = doc.getElementsByTagName("row");
        }

        List<List<String>> rows = new ArrayList<>(rowNodes.getLength());
        for (int r = 0; r < rowNodes.getLength(); r++) {
            Element rowEl = (Element) rowNodes.item(r);
            NodeList children = rowEl.getChildNodes();
            TreeMap<Integer, String> cellsByCol = new TreeMap<>();
            int nextCol = 0;

            for (int c = 0; c < children.getLength(); c++) {
                Node child = children.item(c);
                if (child.getNodeType() != Node.ELEMENT_NODE || !"c".equals(localNameOf(child))) {
                    continue;
                }
                Element cellEl = (Element) child;
                String cellRef = cellEl.getAttribute("r");
                int colIdx = parseColumnIndex(cellRef, nextCol);
                nextCol = colIdx + 1;

                String value = extractCellValue(cellEl, sharedStrings).trim();
                if (!value.isEmpty()) {
                    cellsByCol.put(colIdx, value);
                }
            }

            if (!cellsByCol.isEmpty()) {
                int maxCol = cellsByCol.lastKey();
                List<String> rowList = new ArrayList<>(maxCol + 1);
                for (int col = 0; col <= maxCol; col++) {
                    rowList.add(cellsByCol.getOrDefault(col, ""));
                }
                rows.add(rowList);
            }
        }
        return rows;
    }

    private static String extractCellValue(Element cellEl, List<String> sharedStrings) {
        String type = cellEl.getAttribute("t");
        if ("inlineStr".equals(type)) {
            NodeList isNodes = cellEl.getChildNodes();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < isNodes.getLength(); i++) {
                Node n = isNodes.item(i);
                if (n.getNodeType() == Node.ELEMENT_NODE && "is".equals(localNameOf(n))) {
                    collectTextNodesSkippingPhonetic(n, sb);
                }
            }
            return sb.toString();
        }
        if ("e".equals(type)) {
            return "";
        }

        String rawV = null;
        NodeList children = cellEl.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node n = children.item(i);
            if (n.getNodeType() == Node.ELEMENT_NODE && "v".equals(localNameOf(n))) {
                rawV = n.getTextContent();
                break;
            }
        }
        if (rawV == null) {
            return "";
        }

        if ("s".equals(type)) {
            try {
                int idx = Integer.parseInt(rawV.trim());
                return (idx >= 0 && idx < sharedStrings.size()) ? sharedStrings.get(idx) : "";
            } catch (NumberFormatException ex) {
                return "";
            }
        }
        if ("str".equals(type) || "b".equals(type)) {
            return rawV;
        }

        // Numeric cell (t == "" or t == "n"): normalize 2380600016.0 / 2.380600016E9 -> "2380600016"
        return formatExcelNumericString(rawV.trim());
    }

    static String formatExcelNumericString(String raw) {
        if (raw.isEmpty()) {
            return "";
        }
        try {
            BigDecimal bd = new BigDecimal(raw).stripTrailingZeros();
            if (bd.scale() <= 0) {
                return bd.toPlainString();
            }
            return bd.toPlainString();
        } catch (NumberFormatException ex) {
            return raw;
        }
    }

    private static int parseColumnIndex(String cellRef, int fallbackIndex) {
        if (cellRef == null || cellRef.isEmpty()) {
            return fallbackIndex;
        }
        int col = 0;
        int letters = 0;
        for (int i = 0; i < cellRef.length(); i++) {
            char ch = cellRef.charAt(i);
            if (ch >= 'A' && ch <= 'Z') {
                col = col * 26 + (ch - 'A' + 1);
                letters++;
            } else if (ch >= 'a' && ch <= 'z') {
                col = col * 26 + (ch - 'a' + 1);
                letters++;
            } else {
                break;
            }
        }
        return letters > 0 ? (col - 1) : fallbackIndex;
    }

    private static String convertGridToNormalizedTsv(List<List<String>> grid) {
        if (grid.isEmpty()) {
            return "";
        }

        // Tim dong header neu file Excel la bang danh sach sinh vien co nhieu cot (STT, MSSV, Ho lot, Ten, Lop, Ngay sinh...)
        int headerRowIdx = -1;
        int codeCol = -1;
        int fullNameCol = -1;
        int lastMiddleCol = -1;
        int firstNameCol = -1;
        int emailCol = -1;

        int scanLimit = Math.min(grid.size(), 25);
        for (int r = 0; r < scanLimit; r++) {
            List<String> row = grid.get(r);
            int cCode = -1;
            int cFull = -1;
            int cLast = -1;
            int cFirst = -1;
            int cEmail = -1;

            for (int c = 0; c < row.size(); c++) {
                String norm = normalizeHeaderCell(row.get(c));
                if (norm.isEmpty()) {
                    continue;
                }
                if (cCode < 0 && CODE_HEADERS.contains(norm)) {
                    cCode = c;
                } else if (cFull < 0 && FULL_NAME_HEADERS.contains(norm)) {
                    cFull = c;
                } else if (cLast < 0 && LAST_MIDDLE_HEADERS.contains(norm)) {
                    cLast = c;
                } else if (cFirst < 0 && FIRST_NAME_HEADERS.contains(norm)) {
                    cFirst = c;
                } else if (cEmail < 0 && EMAIL_HEADERS.contains(norm)) {
                    cEmail = c;
                }
            }

            if (cCode >= 0 && (cFull >= 0 || cLast >= 0 || cFirst >= 0)) {
                headerRowIdx = r;
                codeCol = cCode;
                fullNameCol = cFull;
                lastMiddleCol = cLast;
                firstNameCol = cFirst;
                emailCol = cEmail;
                break;
            }
        }

        StringBuilder out = new StringBuilder();
        if (headerRowIdx >= 0) {
            for (int r = headerRowIdx + 1; r < grid.size(); r++) {
                List<String> row = grid.get(r);
                String code = cellAt(row, codeCol);
                if (code.isEmpty()) {
                    continue;
                }
                String fullName;
                if (lastMiddleCol >= 0 && firstNameCol >= 0) {
                    fullName = (cellAt(row, lastMiddleCol) + " " + cellAt(row, firstNameCol)).trim();
                } else if (fullNameCol >= 0) {
                    fullName = cellAt(row, fullNameCol);
                    if (firstNameCol >= 0 && firstNameCol != fullNameCol) {
                        String extraFirst = cellAt(row, firstNameCol);
                        if (!extraFirst.isEmpty()) {
                            fullName = (fullName + " " + extraFirst).trim();
                        }
                    }
                } else {
                    fullName = lastMiddleCol >= 0 ? cellAt(row, lastMiddleCol) : cellAt(row, firstNameCol);
                }

                if (fullName.isEmpty()) {
                    continue;
                }

                out.append(code).append('\t').append(fullName.replaceAll("\\s+", " "));
                if (emailCol >= 0) {
                    String email = cellAt(row, emailCol);
                    if (!email.isEmpty()) {
                        out.append('\t').append(email);
                    }
                }
                out.append('\n');
            }
            return out.toString();
        }

        // Khong co dong header: xuat tung dong khong rong dang TSV
        for (List<String> row : grid) {
            List<String> nonEmpty = new ArrayList<>(row.size());
            for (String cell : row) {
                String trimmed = cell.trim().replaceAll("\\s+", " ");
                if (!trimmed.isEmpty()) {
                    nonEmpty.add(trimmed);
                }
            }
            if (nonEmpty.size() >= 2) {
                out.append(String.join("\t", nonEmpty)).append('\n');
            }
        }
        return out.toString();
    }

    private static String cellAt(List<String> row, int col) {
        if (col < 0 || col >= row.size()) {
            return "";
        }
        return row.get(col).trim();
    }

    private static String normalizeHeaderCell(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim()
                .toLowerCase(Locale.ROOT)
                .replaceAll("[*:()\\[\\]]", "")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static String normalizeZipPath(String path) {
        if (path == null) {
            return "";
        }
        String p = path.replace('\\', '/');
        while (p.startsWith("/")) {
            p = p.substring(1);
        }
        return p;
    }

    private static String localNameOf(Node node) {
        String local = node.getLocalName();
        if (local != null) {
            return local;
        }
        String name = node.getNodeName();
        int colon = name.indexOf(':');
        return colon >= 0 ? name.substring(colon + 1) : name;
    }

    private static Document parseXmlSafely(byte[] xmlBytes) {
        try {
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            dbf.setNamespaceAware(true);
            dbf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            dbf.setFeature("http://xml.org/sax/features/external-general-entities", false);
            dbf.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            dbf.setXIncludeAware(false);
            dbf.setExpandEntityReferences(false);
            DocumentBuilder builder = dbf.newDocumentBuilder();
            return builder.parse(new ByteArrayInputStream(xmlBytes));
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_XLSX",
                    "Cấu trúc XML bên trong tệp Excel (.xlsx) không hợp lệ.");
        }
    }
}
