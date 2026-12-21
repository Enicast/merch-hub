package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Shared cell mapping for the on-screen preview, CSV and an OOXML workbook. */
final class SupplyTable {
    static final String[] KEYS={"shelfName","quantity","price","name","amount","cost"};
    static final String[] LABELS={"Название для полки","Количество","Цена полки","Название в каталоге","Сумма","Себестоимость"};
    static final String XLSX="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String MAIN="http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    private static final String REL="http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private final JSONArray columns, mapping, lines;

    static JSONObject template(JSONObject shelf) throws JSONException {
        JSONArray headings=shelf.optJSONArray("columns");
        if (headings==null) {
            headings=new JSONArray();
            for (String col:shelf.optString("columns","Название,Количество,Цена").split(",",-1))
                headings.put(col.trim());
        }
        if (headings.length()==0) headings.put("Название").put("Количество").put("Цена");
        JSONArray map=shelf.optJSONArray("mapping"), keys=new JSONArray();
        for (int i=0;i<headings.length();i++) {
            String key=map==null ? "" : map.optString(i);
            keys.put(index(key)<0 ? KEYS[i<3 ? i : 0] : key);
        }
        return new JSONObject().put("columns",new JSONArray(headings.toString())).put("mapping",keys);
    }

    static int index(String key) {
        for (int i=0;i<KEYS.length;i++) if (KEYS[i].equals(key)) return i;
        return -1;
    }

    SupplyTable(JSONObject shelf,JSONObject shipment) throws JSONException {
        JSONObject schema=shipment.optJSONObject("template");
        if (schema==null) schema=template(shelf);
        columns=schema.getJSONArray("columns");
        mapping=schema.getJSONArray("mapping");
        lines=shipment.getJSONArray("lines");
    }

    int width() { return columns.length(); }
    int height() { return lines.length()+1; }

    private boolean numeric(int row,int col) {
        String key=mapping.optString(col);
        return row>0 && !key.equals("name") && !key.equals("shelfName");
    }

    static String decimal(long value) {
        return BigDecimal.valueOf(value,2).stripTrailingZeros().toPlainString();
    }

    String cell(int row,int col) {
        if (row==0) return columns.optString(col);
        JSONObject line=lines.optJSONObject(row-1);
        switch (mapping.optString(col)) {
            case "name": return line.optString("name");
            case "quantity": return String.valueOf(line.optInt("quantity"));
            case "price": return decimal(line.optLong("priceKop"));
            case "cost": return decimal(line.optLong("costKop"));
            case "amount": return decimal(Math.multiplyExact(line.optLong("priceKop"),(long)line.optInt("quantity")));
            default: return line.optString("shelfName");
        }
    }

    String csv() {
        StringBuilder out=new StringBuilder("\uFEFF");
        for (int i=0;i<height();i++) {
            for (int j=0;j<width();j++) {
                if (j>0) out.append(';');
                String cell=cell(i,j);
                if (numeric(i,j)) cell=cell.replace('.',',');
                else {
                    String safe=cell.trim();
                    if (!safe.isEmpty() && "=+-@".indexOf(safe.charAt(0))>=0) cell="'"+cell;
                }
                out.append('"').append(cell.replace("\"","\"\"")).append('"');
            }
            out.append("\r\n");
        }
        return out.toString();
    }

    private static String xml(String value) {
        return value.replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\uFFFE\\uFFFF]","")
                .replace("&","&amp;").replace("<","&lt;").replace(">","&gt;");
    }

    private static void part(ZipOutputStream zip,String path,String xml) throws IOException {
        zip.putNextEntry(new ZipEntry(path));
        zip.write(xml.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static String relations(String type,String target) {
        return "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                +"<Relationship Id=\"rId1\" Type=\""+REL+"/"+type+"\" Target=\""+target+"\"/></Relationships>";
    }

    private String worksheet() {
        StringBuilder out=new StringBuilder("<worksheet xmlns=\""+MAIN+"\"><sheetViews><sheetView workbookViewId=\"0\">"
                +"<pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/>"
                +"</sheetView></sheetViews><cols>");
        for (int i=0;i<width();i++) {
            int w=Math.max(numeric(1,i) ? 15 : 34,Math.min(60,columns.optString(i).length()+4));
            out.append("<col min=\"").append(i+1).append("\" max=\"").append(i+1)
                    .append("\" width=\"").append(w).append("\" customWidth=\"1\"/>");
        }
        out.append("</cols><sheetData>");
        for (int i=0;i<height();i++) {
            out.append("<row r=\"").append(i+1).append("\">");
            for (int j=0;j<width();j++) {
                String cell=cell(i,j);
                if (numeric(i,j)) out.append("<c t=\"n\"><v>").append(cell).append("</v></c>");
                else out.append("<c t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                        .append(xml(cell)).append("</t></is></c>");
            }
            out.append("</row>");
        }
        return out.append("</sheetData></worksheet>").toString();
    }

    void write(OutputStream stream,boolean excel) throws IOException {
        if (!excel) {
            stream.write(csv().getBytes(StandardCharsets.UTF_8));
            return;
        }
        try (ZipOutputStream zip=new ZipOutputStream(stream)) {
            part(zip,"[Content_Types].xml","<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                    +"<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                    +"<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                    +"<Override PartName=\"/xl/workbook.xml\" ContentType=\""+XLSX+".main+xml\"/>"
                    +"<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\""+XLSX+".worksheet+xml\"/></Types>");
            part(zip,"_rels/.rels",relations("officeDocument","xl/workbook.xml"));
            part(zip,"xl/workbook.xml","<workbook xmlns=\""+MAIN+"\" xmlns:r=\""+REL+"\">"
                    +"<sheets><sheet name=\"Поставка\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
            part(zip,"xl/_rels/workbook.xml.rels",relations("worksheet","worksheets/sheet1.xml"));
            part(zip,"xl/worksheets/sheet1.xml",worksheet());
        }
    }
}
