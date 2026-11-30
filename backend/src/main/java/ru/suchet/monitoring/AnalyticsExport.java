package ru.suchet.monitoring;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import ru.suchet.monitoring.EnergyAnalytics.BranchMonth;
import ru.suchet.monitoring.EnergyAnalytics.Month;
import ru.suchet.monitoring.EnergyAnalytics.Report;

final class AnalyticsExport {
    private static final String[] HEADERS = {
            "row_type", "month", "branch_code", "branch_name", "region_code", "type_code",
            "area_m2", "heated_area", "visitors", "shipments", "cargo_kg",
            "energy_kwh", "electricity_kwh", "heat_kwh", "gas_m3", "gas_kwh",
            "kwh_per_m2", "kwh_per_visitor", "kwh_per_shipment", "kwh_per_kg",
            "branches_with_data", "branches_total", "gas_excluded", "demo", "reason"
    };

    private AnalyticsExport() {}

    static void csv(Report report, OutputStream output) throws IOException {
        var writer = new OutputStreamWriter(output, StandardCharsets.UTF_8);
        writer.write('\uFEFF');
        csvRow(writer, HEADERS);
        for (var month : report.trend()) csvRow(writer, monthly(month));
        for (var branch : report.branches()) csvRow(writer, branch(report.month(), branch));
        writer.flush();
    }

    private static void csvRow(Writer writer, Object[] row) throws IOException {
        for (int i = 0; i < row.length; i++) {
            if (i > 0) writer.write(';');
            if (row[i] instanceof String value) {
                String significant = value.stripLeading();
                if (!significant.isEmpty() && "=+-@".indexOf(significant.charAt(0)) >= 0) writer.write("\"'");
                else writer.write('"');
                writer.write(value.replace("\"", "\"\""));
                writer.write('"');
            } else if (row[i] != null) writer.write(text(row[i]));
        }
        writer.write("\r\n");
    }

    static void xlsx(Report report, OutputStream output) throws IOException {
        try (var zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
            entry(zip, "[Content_Types].xml", """
                    <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                    <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                    <Default Extension="xml" ContentType="application/xml"/>
                    <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
                    <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                    <Override PartName="/xl/worksheets/sheet2.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                    </Types>
                    """);
            entry(zip, "_rels/.rels", """
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                    <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
                    </Relationships>
                    """);
            entry(zip, "xl/workbook.xml", """
                    <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                              xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                    <bookViews><workbookView/></bookViews>
                    <sheets><sheet name="По месяцам" sheetId="1" r:id="rId1"/>
                    <sheet name="Отделения" sheetId="2" r:id="rId2"/></sheets></workbook>
                    """);
            entry(zip, "xl/_rels/workbook.xml.rels", """
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                    <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                    <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
                    </Relationships>
                    """);
            sheet(zip, 1, report.trend().stream().map(AnalyticsExport::monthly).iterator());
            sheet(zip, 2, report.branches().stream().map(row -> branch(report.month(), row)).iterator());
        }
    }

    private static void entry(ZipOutputStream zip, String path, String xml) throws IOException {
        zip.putNextEntry(new ZipEntry(path));
        zip.write(xml.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static void sheet(ZipOutputStream zip, int number, Iterator<Object[]> rows) throws IOException {
        zip.putNextEntry(new ZipEntry("xl/worksheets/sheet" + number + ".xml"));
        var writer = new OutputStreamWriter(zip, StandardCharsets.UTF_8);
        writer.write("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                + "<sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\""
                + " activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews><sheetData>");
        xlsxRow(writer, HEADERS, 1);
        int index = 1;
        while (rows.hasNext()) xlsxRow(writer, rows.next(), ++index);
        writer.write("</sheetData><autoFilter ref=\"A1:Y" + index + "\"/></worksheet>");
        writer.flush();
        zip.closeEntry();
    }

    private static void xlsxRow(Writer writer, Object[] row, int index) throws IOException {
        writer.write("<row r=\"" + index + "\">");
        for (int i = 0; i < row.length; i++) {
            Object value = row[i];
            if (value == null) continue;
            String address = Character.toString('A' + i) + index;
            if (value instanceof Number) {
                writer.write("<c r=\"" + address + "\"><v>" + text(value) + "</v></c>");
            } else if (value instanceof Boolean flag) {
                writer.write("<c r=\"" + address + "\" t=\"b\"><v>" + (flag ? "1" : "0") + "</v></c>");
            } else {
                writer.write("<c r=\"" + address + "\" t=\"inlineStr\"><is><t xml:space=\"preserve\">"
                        + xml(text(value)) + "</t></is></c>");
            }
        }
        writer.write("</row>");
    }

    private static String text(Object value) {
        return value instanceof BigDecimal number ? number.stripTrailingZeros().toPlainString() : value.toString();
    }

    private static String xml(String value) {
        return value.replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\uFFFE\\uFFFF]", "")
                .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static Object[] monthly(Month month) {
        return new Object[]{"month", month.month(), null, null, null, null,
                null, null, null, null, null,
                month.energyKwh(), month.electricityKwh(), month.heatKwh(), month.gasM3(), month.gasKwh(),
                month.perArea(), month.perVisitor(), month.perShipment(), month.perKg(),
                month.complete(), month.total(), month.gasExcluded(), month.demo(), null};
    }

    private static Object[] branch(String month, BranchMonth row) {
        return new Object[]{"branch", month, row.site().code(), row.site().name(), row.site().regionCode(),
                row.site().typeCode(), row.area(), row.heatedArea(), row.visitors(), row.shipments(), row.cargoKg(),
                row.energyKwh(), row.electricityKwh(), row.heatKwh(), row.gasM3(), row.gasKwh(),
                row.perArea(), row.perVisitor(), row.perShipment(), row.perKg(), null, null,
                row.gasExcluded(), row.demo(), row.reason()};
    }
}
