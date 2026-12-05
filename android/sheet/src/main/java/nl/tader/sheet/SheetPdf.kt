package nl.tader.sheet

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import org.json.JSONObject
import java.io.OutputStream
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** Landscape A4 worksheet export. Wraps cell text and splits long rows and columns across pages. */
object SheetPdf {
 private const val PAGE_WIDTH=842
 private const val PAGE_HEIGHT=595
 private const val MARGIN=32f
 private const val ROW_HEADER=26f
 private const val COL_HEADER=20f
 private const val TITLE=24f
 private data class Cell(val x:Float,val width:Float,val fill:Int?,val border:Boolean,val layout:StaticLayout?)
 private fun cellKeys(obj:JSONObject)=obj.keys().asSequence().filter{it.matches(Regex("[A-Z](?:[1-9]|[1-9][0-9]|100)"))}.toList()

 fun write(title:String,cells:JSONObject,formats:JSONObject,widths:JSONObject,results:JSONObject,locale:Locale,output:OutputStream){
  val keys=(cellKeys(cells)+cellKeys(formats)).distinct()
  val lastColumn=keys.maxOfOrNull{it[0]-'A'}?:0;val lastRow=keys.maxOfOrNull{it.drop(1).toInt()}?:1
  val pageContent=PAGE_WIDTH-2*MARGIN-ROW_HEADER
  fun columnWidth(c:Int):Float {val value=widths.optDouble(('A'.code+c).toChar().toString(),Double.NaN);return if(value.isFinite())(value.coerceIn(40.0,600.0)*.75).toFloat() else 90f}
  val groups=mutableListOf<IntRange>();var first=0
  while(first<=lastColumn){var last=first;var total=0f;while(last<=lastColumn&&total+columnWidth(last)<=pageContent){total+=columnWidth(last);last++};if(last==first)last++;groups.add(first until last);first=last}
  val document=PdfDocument();val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);var page:PdfDocument.Page?=null;var pageNumber=0;var y=0f
  fun newPage(group:IntRange){
   page?.let{document.finishPage(it)}
   val next=document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH,PAGE_HEIGHT,++pageNumber).create());page=next;val canvas=next.canvas
   paint.color=Color.BLACK;paint.style=android.graphics.Paint.Style.FILL;paint.typeface=Typeface.DEFAULT_BOLD;paint.textSize=12f;canvas.drawText(title,MARGIN,MARGIN+12f,paint)
   y=MARGIN+TITLE;paint.textSize=10f;var x=MARGIN+ROW_HEADER
   for(c in group){val width=columnWidth(c);paint.color=0xffeeeeee.toInt();canvas.drawRect(x,y,x+width,y+COL_HEADER,paint);paint.color=Color.DKGRAY;canvas.drawText(('A'.code+c).toChar().toString(),x+4,y+14,paint);paint.style=android.graphics.Paint.Style.STROKE;canvas.drawRect(x,y,x+width,y+COL_HEADER,paint);paint.style=android.graphics.Paint.Style.FILL;x+=width}
   y+=COL_HEADER
  }
  try{
   for(group in groups){
    newPage(group)
    for(row in 1..lastRow){
     var x=MARGIN+ROW_HEADER;var rowHeight=22f;val rendered=mutableListOf<Cell>()
     for(c in group){
      val id="${('A'.code+c).toChar()}$row";val raw=cells.optString(id);val style=formats.optJSONObject(id);val width=columnWidth(c)
      val typed=if(raw.startsWith("="))results.optJSONObject(id)else null
      val kind=if(raw.startsWith("="))typed?.optString("t")?:"" else SheetValues.literalKind(raw)
      val value=if(raw.startsWith("="))typed?.optString("v")?:"…" else raw.removePrefix("'")
      val display=SheetValues.format(value,kind,style?.optString("number","auto")?:"auto",locale)
      val flags=(if(style?.optBoolean("bold")==true)Typeface.BOLD else 0) or (if(style?.optBoolean("italic")==true)Typeface.ITALIC else 0)
      val textPaint=TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply{color=Color.BLACK;textSize=(style?.optInt("size",12)?:12).coerceIn(6,72).toFloat();typeface=Typeface.create(style?.optString("font","sans-serif")?:"sans-serif",flags);isUnderlineText=style?.optBoolean("underline")==true;density=1f}
      val align=style?.optString("align","auto")?:"auto";val alignment=when{align=="center"||align=="auto"&&kind in listOf("b","e")->Layout.Alignment.ALIGN_CENTER;align=="right"||align=="auto"&&kind=="n"->Layout.Alignment.ALIGN_OPPOSITE;else->Layout.Alignment.ALIGN_NORMAL}
      val layout=if(display.isEmpty())null else StaticLayout.Builder.obtain(display,0,display.length,textPaint,max(1,(width-8).toInt())).setAlignment(alignment).setIncludePad(false).build()
      rowHeight=max(rowHeight,(layout?.height?:0)+8f)
      rendered.add(Cell(x,width,if(style?.has("fill")==true)style.optInt("fill")else null,style?.optBoolean("border")==true,layout));x+=width
     }
     val bodyHeight=PAGE_HEIGHT-2*MARGIN-TITLE-COL_HEADER
     if(rowHeight<=bodyHeight&&y+rowHeight>PAGE_HEIGHT-MARGIN)newPage(group)
     var consumed=0f
     while(consumed<rowHeight){
      if(y>=PAGE_HEIGHT-MARGIN-1f)newPage(group)
      val available=PAGE_HEIGHT-MARGIN-y
      var boundary=min(rowHeight,consumed+available)
      // Avoid slicing through a rendered line when an unusually tall row
      // continues onto another page. Intersect safe line boundaries across cells.
      if(boundary<rowHeight){
       var changed:Boolean
       do{
        changed=false
        for(cell in rendered){val layout=cell.layout?:continue;val relative=boundary-4f
         if(relative>0&&relative<layout.height){val line=layout.getLineForVertical(relative.toInt());val top=4f+layout.getLineTop(line);val bottom=4f+layout.getLineBottom(line)
          if(boundary>top+.01f&&boundary<bottom-.01f){boundary=top;changed=true}
         }
        }
       }while(changed&&boundary>consumed)
       if(boundary<=consumed+.01f)boundary=min(rowHeight,consumed+available)
      }
      val segment=boundary-consumed;val canvas=page!!.canvas
      paint.typeface=Typeface.DEFAULT;paint.textSize=9f;paint.style=android.graphics.Paint.Style.FILL;paint.color=Color.DKGRAY;canvas.drawText(row.toString(),MARGIN+2,y+13,paint)
      for(cell in rendered){
       cell.fill?.let{paint.color=it;paint.style=android.graphics.Paint.Style.FILL;canvas.drawRect(cell.x,y,cell.x+cell.width,y+segment,paint)}
       paint.color=if(cell.border)Color.BLACK else 0xffbbbbbb.toInt();paint.strokeWidth=if(cell.border)1f else .4f;paint.style=android.graphics.Paint.Style.STROKE;canvas.drawRect(cell.x,y,cell.x+cell.width,y+segment,paint);paint.style=android.graphics.Paint.Style.FILL
       cell.layout?.let{layout->canvas.save();canvas.clipRect(cell.x,y,cell.x+cell.width,y+segment);canvas.translate(cell.x+4,y+4-consumed);layout.draw(canvas);canvas.restore()}
      }
      consumed+=segment;y+=segment
      if(consumed<rowHeight)newPage(group)
     }
    }
   }
   page?.let{document.finishPage(it)};page=null;document.writeTo(output)
  }finally{page?.let{document.finishPage(it)};document.close()}
 }
}
