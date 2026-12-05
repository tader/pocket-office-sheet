package nl.tader.sheet

import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.text.*
import android.text.style.*
import android.view.*
import android.widget.*
import nl.tader.toolkit.*
import java.util.Locale

/** Inline bilingual text: Dutch when the UI language is Dutch, English otherwise. */
internal fun tr(nl:String,en:String)=if(Ui.locale().language=="nl")nl else en

/** One built-in function of the Rust formula engine (native/core/src/formula.rs). */
internal data class FormulaFunction(val name:String,val syntax:String,val nl:String,val en:String,val example:String){
 fun description()=tr(nl,en)
}

/** Function reference shown by Extra › Functies and F1. Arguments are separated by ';' (',' also works). */
internal object FormulaReference {
 val all=listOf(
  F("SUM","SUM(getal1; [getal2]; …)","Telt getallen en bereiken op.","Adds numbers and ranges.","=SUM(A1:A10)"),
  F("AVERAGE","AVERAGE(getal1; [getal2]; …)","Gemiddelde van de getallen.","Average of the numbers.","=AVERAGE(B2:B9)"),
  F("MIN","MIN(getal1; [getal2]; …)","Kleinste getal.","Smallest number.","=MIN(A1:A10)"),
  F("MAX","MAX(getal1; [getal2]; …)","Grootste getal.","Largest number.","=MAX(A1:A10)"),
  F("PRODUCT","PRODUCT(getal1; [getal2]; …)","Vermenigvuldigt de getallen.","Multiplies the numbers.","=PRODUCT(A1:A3)"),
  F("COUNT","COUNT(waarde1; [waarde2]; …)","Telt cellen met een getal.","Counts cells that contain a number.","=COUNT(A1:A10)"),
  F("COUNTA","COUNTA(waarde1; [waarde2]; …)","Telt niet-lege cellen.","Counts non-empty cells.","=COUNTA(A1:A10)"),
  F("COUNTBLANK","COUNTBLANK(bereik)","Telt lege cellen.","Counts empty cells.","=COUNTBLANK(A1:A10)"),
  F("COUNTIF","COUNTIF(bereik; criterium)","Telt cellen die aan het criterium voldoen (\">5\", \"a*\", \"<>x\").","Counts cells that meet the criterion (\">5\", \"a*\", \"<>x\").","=COUNTIF(A1:A10;\">5\")"),
  F("SUMIF","SUMIF(bereik; criterium; [somb_bereik])","Telt waarden op waar het criterium klopt.","Adds values where the criterion matches.","=SUMIF(A1:A9;\"appel\";B1:B9)"),
  F("AVERAGEIF","AVERAGEIF(bereik; criterium; [gem_bereik])","Gemiddelde waar het criterium klopt.","Average where the criterion matches.","=AVERAGEIF(B1:B9;\">0\")"),
  F("IF","IF(voorwaarde; dan; [anders])","Kiest een waarde op basis van een voorwaarde.","Chooses a value based on a condition.","=IF(A1>10;\"hoog\";\"laag\")"),
  F("IFS","IFS(voorw1; waarde1; [voorw2; waarde2]; …)","Eerste waarde waarvan de voorwaarde klopt.","First value whose condition is true.","=IFS(A1>90;\"A\";A1>70;\"B\";TRUE;\"C\")"),
  F("IFERROR","IFERROR(waarde; bij_fout)","Vervangt een foutwaarde.","Replaces an error value.","=IFERROR(A1/B1;0)"),
  F("IFNA","IFNA(waarde; bij_nb)","Vervangt alleen #N/B.","Replaces only #N/B (not found).","=IFNA(MATCH(\"x\";A1:A9;0);\"-\")"),
  F("AND","AND(logisch1; [logisch2]; …)","WAAR als alles waar is.","TRUE when all are true.","=AND(A1>0;A1<10)"),
  F("OR","OR(logisch1; [logisch2]; …)","WAAR als er één waar is.","TRUE when any is true.","=OR(A1=\"ja\";B1=\"ja\")"),
  F("XOR","XOR(logisch1; [logisch2]; …)","WAAR bij een oneven aantal ware waarden.","TRUE for an odd number of true values.","=XOR(A1;B1)"),
  F("NOT","NOT(logisch)","Keert WAAR/ONWAAR om.","Reverses TRUE/FALSE.","=NOT(ISBLANK(A1))"),
  F("CHOOSE","CHOOSE(index; waarde1; [waarde2]; …)","Kiest de n-de waarde.","Picks the n-th value.","=CHOOSE(2;\"a\";\"b\";\"c\")"),
  F("TRUE","TRUE()","De logische waarde WAAR.","The logical value TRUE.","=TRUE()"),
  F("FALSE","FALSE()","De logische waarde ONWAAR.","The logical value FALSE.","=FALSE()"),
  F("ISBLANK","ISBLANK(waarde)","WAAR als de cel leeg is.","TRUE when the cell is empty.","=ISBLANK(A1)"),
  F("ISNUMBER","ISNUMBER(waarde)","WAAR bij een getal.","TRUE for a number.","=ISNUMBER(A1)"),
  F("ISTEXT","ISTEXT(waarde)","WAAR bij tekst.","TRUE for text.","=ISTEXT(A1)"),
  F("ISLOGICAL","ISLOGICAL(waarde)","WAAR bij WAAR/ONWAAR.","TRUE for TRUE/FALSE.","=ISLOGICAL(A1)"),
  F("ISERROR","ISERROR(waarde)","WAAR bij elke foutwaarde.","TRUE for any error value.","=ISERROR(A1/B1)"),
  F("ISNA","ISNA(waarde)","WAAR bij #N/B.","TRUE for #N/B.","=ISNA(MATCH(1;A1:A9;0))"),
  F("INDIRECT","INDIRECT(adres_tekst; [a1])","Verwijzing uit tekst, zoals \"B\"&A1.","Reference from text, such as \"B\"&A1.","=INDIRECT(\"B\"&A1)"),
  F("ADDRESS","ADDRESS(rij; kolom; [abs]; [a1]; [blad])","Celadres als tekst.","Cell address as text.","=ADDRESS(2;3)"),
  F("INDEX","INDEX(bereik; rij; [kolom])","Waarde (verwijzing) op rij en kolom.","Value (reference) at row and column.","=INDEX(A1:C9;2;3)"),
  F("MATCH","MATCH(zoekwaarde; bereik; [type])","Positie van een waarde (0 = exact).","Position of a value (0 = exact).","=MATCH(\"peer\";A1:A9;0)"),
  F("VLOOKUP","VLOOKUP(zoekwaarde; tabel; kolom; [benaderen])","Zoekt in de eerste kolom, geeft een andere kolom.","Looks up in the first column, returns another column.","=VLOOKUP(\"peer\";A1:C9;3;FALSE)"),
  F("HLOOKUP","HLOOKUP(zoekwaarde; tabel; rij; [benaderen])","Zoekt in de eerste rij, geeft een andere rij.","Looks up in the first row, returns another row.","=HLOOKUP(\"Q1\";A1:F3;2;FALSE)"),
  F("OFFSET","OFFSET(start; rijen; kolommen; [hoogte]; [breedte])","Verschoven verwijzing.","Shifted reference.","=SUM(OFFSET(A1;1;0;3;1))"),
  F("ROW","ROW([verwijzing])","Rijnummer.","Row number.","=ROW(B7)"),
  F("COLUMN","COLUMN([verwijzing])","Kolomnummer.","Column number.","=COLUMN(C1)"),
  F("ROWS","ROWS(bereik)","Aantal rijen.","Number of rows.","=ROWS(A1:A9)"),
  F("COLUMNS","COLUMNS(bereik)","Aantal kolommen.","Number of columns.","=COLUMNS(A1:D1)"),
  F("LEN","LEN(tekst)","Aantal tekens.","Number of characters.","=LEN(A1)"),
  F("LEFT","LEFT(tekst; [aantal])","Eerste tekens.","First characters.","=LEFT(A1;3)"),
  F("RIGHT","RIGHT(tekst; [aantal])","Laatste tekens.","Last characters.","=RIGHT(A1;2)"),
  F("MID","MID(tekst; start; aantal)","Tekens vanaf een positie.","Characters from a position.","=MID(A1;2;3)"),
  F("UPPER","UPPER(tekst)","Hoofdletters.","Upper case.","=UPPER(A1)"),
  F("LOWER","LOWER(tekst)","Kleine letters.","Lower case.","=LOWER(A1)"),
  F("PROPER","PROPER(tekst)","Elk Woord Met Een Hoofdletter.","Each Word Capitalised.","=PROPER(A1)"),
  F("TRIM","TRIM(tekst)","Haalt overtollige spaties weg.","Removes extra spaces.","=TRIM(A1)"),
  F("CONCAT","CONCAT(tekst1; [tekst2]; …)","Plakt teksten en bereiken aan elkaar.","Joins texts and ranges.","=CONCAT(A1;\" \";B1)"),
  F("CONCATENATE","CONCATENATE(tekst1; [tekst2]; …)","Zelfde als CONCAT.","Same as CONCAT.","=CONCATENATE(A1;B1)"),
  F("TEXT","TEXT(waarde; notatie)","Getal of datum als tekst (\"0.00\", \"#,##0\", \"0%\", \"dd-mm-yyyy\").","Number or date as text (\"0.00\", \"#,##0\", \"0%\", \"dd-mm-yyyy\").","=TEXT(TODAY();\"dd-mm-yyyy\")"),
  F("VALUE","VALUE(tekst)","Tekst naar getal.","Text to number.","=VALUE(\"12.5\")"),
  F("EXACT","EXACT(tekst1; tekst2)","Gelijk, hoofdlettergevoelig.","Equal, case-sensitive.","=EXACT(A1;B1)"),
  F("ROUND","ROUND(getal; [decimalen])","Afronden.","Rounds.","=ROUND(A1;2)"),
  F("ROUNDUP","ROUNDUP(getal; [decimalen])","Afronden van nul af.","Rounds away from zero.","=ROUNDUP(A1;0)"),
  F("ROUNDDOWN","ROUNDDOWN(getal; [decimalen])","Afronden naar nul.","Rounds toward zero.","=ROUNDDOWN(A1;0)"),
  F("ABS","ABS(getal)","Absolute waarde.","Absolute value.","=ABS(-4)"),
  F("INT","INT(getal)","Naar beneden afronden op een geheel getal.","Rounds down to an integer.","=INT(7.8)"),
  F("MOD","MOD(getal; deler)","Rest na deling.","Remainder after division.","=MOD(10;3)"),
  F("SQRT","SQRT(getal)","Vierkantswortel.","Square root.","=SQRT(16)"),
  F("POWER","POWER(getal; macht)","Machtsverheffen (zelfde als ^).","Raises to a power (same as ^).","=POWER(2;8)"),
  F("SIGN","SIGN(getal)","Teken: -1, 0 of 1.","Sign: -1, 0 or 1.","=SIGN(A1)"),
  F("TODAY","TODAY()","Datum van vandaag (gebruik notatie Datum).","Today's date (use the Date format).","=TODAY()"),
  F("NOW","NOW()","Datum en tijd van nu.","Current date and time.","=NOW()"),
  F("DATE","DATE(jaar; maand; dag)","Maakt een datum.","Builds a date.","=DATE(2026;12;31)"),
  F("YEAR","YEAR(datum)","Jaar van een datum.","Year of a date.","=YEAR(TODAY())"),
  F("MONTH","MONTH(datum)","Maand van een datum.","Month of a date.","=MONTH(TODAY())"),
  F("DAY","DAY(datum)","Dag van een datum.","Day of a date.","=DAY(TODAY())"),
  F("WEEKDAY","WEEKDAY(datum)","Weekdag, zondag = 1.","Day of the week, Sunday = 1.","=WEEKDAY(TODAY())"),
 )
 private fun F(name:String,syntax:String,nl:String,en:String,example:String)=FormulaFunction(name,syntax,nl,en,example)
 fun find(name:String)=all.firstOrNull{it.name.equals(name,ignoreCase=true)}
 /** Name-prefix matches first, then name or description matches in either language. */
 fun search(query:String):List<FormulaFunction>{
  val q=query.trim().lowercase(Locale.ROOT);if(q.isEmpty())return all
  val prefix=all.filter{it.name.lowercase(Locale.ROOT).startsWith(q)}
  return prefix+all.filter{it !in prefix&&(it.name.lowercase(Locale.ROOT).contains(q)||it.nl.lowercase().contains(q)||it.en.lowercase(Locale.ROOT).contains(q))}
 }
}

/** What the hint line under the formula input shows while a formula is typed. */
internal object FormulaHints {
 /** Identifier immediately before the cursor, or "" (cell references like A1 are not names). */
 fun token(text:String,cursor:Int):String{
  if(!text.startsWith("="))return "";val end=cursor.coerceIn(0,text.length);var start=end
  while(start>1&&(text[start-1].isLetterOrDigit()||text[start-1]=='.'||text[start-1]=='_'))start--
  val t=text.substring(start,end);if(t.isEmpty()||!t[0].isLetter()||insideString(text,start))return ""
  return t
 }
 private fun insideString(text:String,at:Int)=text.substring(0,at).count{it=='"'}%2==1
 /** Functions whose name starts with the token before the cursor. */
 fun completions(text:String,cursor:Int):List<FormulaFunction>{val t=token(text,cursor);if(t.isEmpty())return emptyList();return FormulaReference.all.filter{it.name.startsWith(t.uppercase(Locale.ROOT))}}
 /** Innermost function call that is still open at the cursor, with the 0-based argument index. */
 fun openCall(text:String,cursor:Int):Pair<FormulaFunction,Int>?{
  if(!text.startsWith("="))return null
  val stack=ArrayList<Pair<String,Int>>();var quoted=false;var i=1;val end=cursor.coerceIn(0,text.length)
  while(i<end){val c=text[i]
   when{
    c=='"'->quoted=!quoted
    quoted->{}
    c=='('->{var s=i;while(s>1&&(text[s-1].isLetterOrDigit()||text[s-1]=='.'||text[s-1]=='_'))s--;stack+=text.substring(s,i).uppercase(Locale.ROOT) to 0}
    c==')'->if(stack.isNotEmpty())stack.removeAt(stack.size-1)
    (c==';'||c==',')&&stack.isNotEmpty()->{val top=stack.removeAt(stack.size-1);stack+=top.first to top.second+1}
   };i++
  }
  for(k in stack.indices.reversed()){val f=FormulaReference.find(stack[k].first);if(f!=null)return f to stack[k].second}
  return null
 }
 /** Syntax with the active argument in bold; null when there is nothing to show. */
 fun hint(text:String,cursor:Int):CharSequence?{
  val matches=completions(text,cursor)
  if(matches.isNotEmpty()){
   val first=matches[0];val more=matches.drop(1).take(4).joinToString(", "){it.name}
   val s=SpannableStringBuilder(first.syntax);s.setSpan(StyleSpan(Typeface.BOLD),0,first.name.length,0);s.append(" · ").append(first.description())
   if(more.isNotEmpty())s.append("   ").append(tr("ook: ","also: ")).append(more)
   s.append("   ").append(tr("Tab vult aan","Tab completes"));return s
  }
  val (f,arg)=openCall(text,cursor)?:return null
  val s=SpannableStringBuilder(f.syntax);argumentSpan(f.syntax,arg)?.let{s.setSpan(StyleSpan(Typeface.BOLD),it.first,it.last+1,0)};s.append(" · ").append(f.description());return s
 }
 /** Character range of argument [n] inside a syntax string like "IF(voorwaarde; dan; [anders])". */
 fun argumentSpan(syntax:String,n:Int):IntRange?{
  val open=syntax.indexOf('(');val close=syntax.lastIndexOf(')');if(open<0||close<=open+1)return null
  val parts=syntax.substring(open+1,close).split(';');if(parts.isEmpty())return null
  val repeat=parts.last().trim()=="…";val k=if(n<parts.size-(if(repeat)1 else 0))n else if(repeat)(parts.size-2).coerceAtLeast(0) else return null
  var at=open+1;for(p in 0 until k)at+=parts[p].length+1
  val raw=parts[k];val lead=raw.length-raw.trimStart().length;return (at+lead) until (at+raw.trimEnd().length)
 }
}

/** Searchable function list. Enter or a tap picks a function; [pick] receives its name. */
internal class FormulaReferenceDialog(context:Context,query:String,private val pick:(String)->Unit){
 private var choices=FormulaReference.search(query)
 private var selected=0
 private val density=context.resources.displayMetrics.density
 private val field=EditText(context).apply{UiStyle.bindText(this);hint=tr("Functie zoeken…","Search functions…");descriptionUi("Functie zoeken");setSingleLine(true);setText(query);setSelection(text.length)}
 private val list=ListView(context).apply{descriptionUi("Functies");choiceMode=ListView.CHOICE_MODE_SINGLE}
 private val adapter=object:BaseAdapter(){
  override fun getCount()=choices.size
  override fun getItem(position:Int)=choices[position]
  override fun getItemId(position:Int)=position.toLong()
  override fun getView(position:Int,convert:View?,parent:ViewGroup):View{
   val view=convert as? TextView?:TextView(context).apply{setPadding((10*density).toInt(),(6*density).toInt(),(10*density).toInt(),(6*density).toInt());textSize=14f}
   val f=choices[position];view.setTextColor(UiStyle.current().ink)
   val s=SpannableStringBuilder(f.syntax);s.setSpan(StyleSpan(Typeface.BOLD),0,f.name.length,0);s.append("\n").append(f.description());val ex=s.length;s.append("\n").append(f.example)
   s.setSpan(TypefaceSpan("monospace"),ex,s.length,0);s.setSpan(RelativeSizeSpan(.9f),ex,s.length,0);view.text=s;view.contentDescription="${f.name}: ${f.description()}";return view
  }
 }
 private val count=TextView(context).apply{textSize=11f}
 private val panel=LinearLayout(context).apply{orientation=LinearLayout.VERTICAL;addView(field);addView(list,LinearLayout.LayoutParams(-1,(260*density).toInt()));addView(count)}
 val dialog:AlertDialog=EpocDialogBuilder(context).titleUi{tr("Functies","Functions")}.setView(panel).positiveUi({tr("Invoegen","Insert")},null).negativeUi({tr("Sluiten","Close")},null).createUi()
 private fun accept(){choices.getOrNull(selected)?.let{dialog.dismiss();pick(it.name)}}
 init{
  UiStyle.watch(list,"formula-reference-theme"){list.setBackgroundColor(UiStyle.current().paper);list.selector=android.graphics.drawable.ColorDrawable(UiStyle.current().selection);count.setTextColor(UiStyle.current().ink)}
  list.adapter=adapter
  field.addTextChangedListener(object:TextWatcher{
   override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
   override fun afterTextChanged(s:Editable?){}
   override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){filter()}
  })
  list.onItemClickListener=AdapterView.OnItemClickListener{_,_,n,_->selected=n;accept()}
  list.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{override fun onNothingSelected(p:AdapterView<*>?){};override fun onItemSelected(p:AdapterView<*>?,v:View?,n:Int,id:Long){selected=n}}
  dialog.setOnKeyListener{_,key,event->
   val plain=!event.isCtrlPressed&&!event.isAltPressed&&!event.isMetaPressed&&!event.isShiftPressed
   when{
    key==KeyEvent.KEYCODE_ESCAPE->{if(event.action==KeyEvent.ACTION_DOWN)dialog.cancel();true}
    plain&&dialog.currentFocus===field&&key in listOf(KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_PAGE_UP,KeyEvent.KEYCODE_PAGE_DOWN)->{if(event.action==KeyEvent.ACTION_DOWN){val step=when(key){KeyEvent.KEYCODE_DPAD_UP->-1;KeyEvent.KEYCODE_DPAD_DOWN->1;KeyEvent.KEYCODE_PAGE_UP->-6;else->6};selected=(selected+step).coerceIn(0,(choices.size-1).coerceAtLeast(0));highlight()};true}
    plain&&key in listOf(KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_NUMPAD_ENTER)&&(dialog.currentFocus===field||dialog.currentFocus===list)->{if(event.action==KeyEvent.ACTION_DOWN&&event.repeatCount==0)accept();true}
    else->false
   }
  }
 }
 private fun highlight(){if(choices.isNotEmpty()){list.setItemChecked(selected,true);list.setSelection(selected)};dialog.getButton(-1)?.isEnabled=choices.isNotEmpty();count.text=tr("${choices.size} functies · ↑/↓ kiezen · Enter invoegen","${choices.size} functions · ↑/↓ choose · Enter inserts")}
 private fun filter(){choices=FormulaReference.search(field.text.toString());selected=0;adapter.notifyDataSetChanged();highlight()}
 fun show(){dialog.showUi();dialog.getButton(-1).setOnClickListener{accept()};highlight();field.requestFocus()}
}
