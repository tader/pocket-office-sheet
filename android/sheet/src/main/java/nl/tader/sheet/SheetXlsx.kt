package nl.tader.sheet

import org.json.JSONObject
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Writes a single-sheet OOXML workbook. Formula caches are deliberately omitted and recalculated by Excel. */
object SheetXlsx {
 private const val NS="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
 private fun xml(s:String):String=buildString{for(c in s){require(c=='\t'||c=='\n'||c=='\r'||c>=' '){"Unsupported XML character"};append(when(c){'&'->"&amp;";'<'->"&lt;";'>'->"&gt;";'\"'->"&quot;";'\''->"&apos;";else->c.toString()})}}
 private fun keys(j:JSONObject)=j.keys().asSequence().filter{it.matches(Regex("[A-Z](?:[1-9]|[1-9][0-9]|100)"))}.toList()
 /** OOXML formulas use invariant English names and commas, even in a Dutch Excel. */
 internal fun formula(source:String):String {
  val aliases=mapOf("SOM" to "SUM","GEMIDDELDE" to "AVERAGE","AANTAL" to "COUNT","ALS" to "IF")
  val booleans=mapOf("WAAR" to "TRUE","ONWAAR" to "FALSE")
  val futureFunctions=setOf("CONCAT","IFNA","IFS","XOR")
  val result=StringBuilder();var i=0
  while(i<source.length){val c=source[i]
   when{
    c=='"'->{result.append(c);i++;while(i<source.length){val ch=source[i++];result.append(ch);if(ch=='"'){if(i<source.length&&source[i]=='"'){result.append(source[i++])}else break}}}
    c.isLetter()||c=='_'||c=='$'->{val start=i;i++;while(i<source.length&&(source[i].isLetterOrDigit()||source[i]=='_'||source[i]=='.'||source[i]=='$'))i++;val word=source.substring(start,i);val upper=word.uppercase(Locale.ROOT);var next=i;while(next<source.length&&source[next].isWhitespace())next++;val replacement=booleans[upper]?:if(next<source.length&&source[next]=='(')aliases[upper]?:if(upper in futureFunctions)"_xlfn.$upper" else null else null;result.append(replacement?:word)}
    c==';'->{result.append(',');i++}
    else->{result.append(c);i++}
   }
  }
  return result.toString()
 }
 private data class Style(val font:String,val size:Int,val bold:Boolean,val italic:Boolean,val underline:Boolean,val fill:Int?,val border:Boolean,val align:String,val number:String){
  companion object{fun from(j:JSONObject?)=Style(j?.optString("font","sans-serif")?:"sans-serif",j?.optInt("size",12)?.coerceIn(6,72)?:12,j?.optBoolean("bold")?:false,j?.optBoolean("italic")?:false,j?.optBoolean("underline")?:false,if(j?.has("fill")==true)j.optInt("fill")else null,j?.optBoolean("border")?:false,j?.optString("align","auto")?:"auto",j?.optString("number","auto")?:"auto")}
 }
 fun write(cells:JSONObject,formats:JSONObject,widths:JSONObject,output:OutputStream){
  val ids=(keys(cells)+keys(formats)).distinct().sortedWith(compareBy({it.drop(1).toInt()},{it[0]}))
  val styles=mutableListOf(Style.from(null));val indexes=mutableMapOf<String,Int>()
  for(id in ids){val style=Style.from(formats.optJSONObject(id));val index=styles.indexOf(style).let{if(it>=0)it else{styles.add(style);styles.lastIndex}};indexes[id]=index}
  val fonts=styles.map{listOf(it.font,it.size,it.bold,it.italic,it.underline)}.distinct()
  val fills=styles.mapNotNull{it.fill}.distinct()
  val sheet=StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><worksheet xmlns=\"$NS\">")
  val cols=(0..25).mapNotNull{c->val n=widths.optDouble(('A'.code+c).toChar().toString(),Double.NaN);if(n.isFinite())c to (n.coerceIn(40.0,600.0)/7.0)else null}
  if(cols.isNotEmpty()){sheet.append("<cols>");for((c,w) in cols)sheet.append("<col min=\"${c+1}\" max=\"${c+1}\" width=\"$w\" customWidth=\"1\"/>");sheet.append("</cols>")}
  sheet.append("<sheetData>")
  for((row,group) in ids.groupBy{it.drop(1).toInt()}){sheet.append("<row r=\"$row\">");for(id in group){
   val raw=cells.optString(id,"");val style=indexes.getValue(id);val attr=" r=\"$id\" s=\"$style\""
   when{
    raw.startsWith("=")->sheet.append("<c$attr><f>${xml(formula(raw.drop(1)))}</f></c>")
    raw.isEmpty()->sheet.append("<c$attr/>")
    SheetValues.literalKind(raw)=="n"->{val trimmed=raw.trim();val n=if(trimmed.endsWith('%'))trimmed.dropLast(1).toDoubleOrNull()?.div(100)else trimmed.toDoubleOrNull();if(n!=null&&n.isFinite())sheet.append("<c$attr><v>$n</v></c>")else sheet.append("<c$attr t=\"inlineStr\"><is><t xml:space=\"preserve\">${xml(raw)}</t></is></c>")}
    SheetValues.literalKind(raw)=="b"->{val value=if(raw.trim().uppercase(Locale.ROOT) in listOf("TRUE","WAAR"))1 else 0;sheet.append("<c$attr t=\"b\"><v>$value</v></c>")}
    else->sheet.append("<c$attr t=\"inlineStr\"><is><t xml:space=\"preserve\">${xml(raw.removePrefix("'"))}</t></is></c>")
   }
  };sheet.append("</row>")};sheet.append("</sheetData></worksheet>")
  val styleXml=StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><styleSheet xmlns=\"$NS\"><numFmts count=\"1\"><numFmt numFmtId=\"164\" formatCode=\"&quot;€&quot;#,##0.00\"/></numFmts><fonts count=\"${fonts.size}\">")
  for(f in fonts){val family=when(f[0]){"serif"->"Times New Roman";"monospace"->"Courier New";else->"Arial"};styleXml.append("<font><sz val=\"${f[1]}\"/><name val=\"$family\"/>");if(f[2]==true)styleXml.append("<b/>");if(f[3]==true)styleXml.append("<i/>");if(f[4]==true)styleXml.append("<u/>");styleXml.append("</font>")}
  styleXml.append("</fonts><fills count=\"${fills.size+2}\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill>")
  for(fill in fills){val rgb=String.format(Locale.ROOT,"%08X",fill);styleXml.append("<fill><patternFill patternType=\"solid\"><fgColor rgb=\"$rgb\"/><bgColor indexed=\"64\"/></patternFill></fill>")}
  styleXml.append("</fills><borders count=\"2\"><border><left/><right/><top/><bottom/><diagonal/></border><border><left style=\"thin\"/><right style=\"thin\"/><top style=\"thin\"/><bottom style=\"thin\"/><diagonal/></border></borders><cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs><cellXfs count=\"${styles.size}\">")
  for(s in styles){val font=fonts.indexOf(listOf(s.font,s.size,s.bold,s.italic,s.underline));val fill=s.fill?.let{fills.indexOf(it)+2}?:0;val number=when(s.number){"decimal"->2;"integer"->1;"euro"->164;"percent"->10;"date"->14;"scientific"->11;else->0};val alignment=if(s.align in listOf("left","center","right"))"<alignment horizontal=\"${s.align}\"/>" else "";styleXml.append("<xf numFmtId=\"$number\" fontId=\"$font\" fillId=\"$fill\" borderId=\"${if(s.border)1 else 0}\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyNumberFormat=\"1\"${if(alignment.isNotEmpty())" applyAlignment=\"1\"" else ""}>$alignment</xf>")}
  styleXml.append("</cellXfs><cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles></styleSheet>")
  ZipOutputStream(output).use{zip->fun entry(name:String,body:String){zip.putNextEntry(ZipEntry(name));zip.write(body.toByteArray(Charsets.UTF_8));zip.closeEntry()}
   entry("[Content_Types].xml","""<?xml version="1.0" encoding="UTF-8"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/></Types>""")
   entry("_rels/.rels","""<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
   entry("xl/workbook.xml","""<?xml version="1.0" encoding="UTF-8"?><workbook xmlns="$NS" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Sheet" sheetId="1" r:id="rId1"/></sheets><calcPr calcMode="auto" fullCalcOnLoad="1" forceFullCalc="1"/></workbook>""")
   entry("xl/_rels/workbook.xml.rels","""<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""")
   entry("xl/worksheets/sheet1.xml",sheet.toString());entry("xl/styles.xml",styleXml.toString())
  }
 }
}
