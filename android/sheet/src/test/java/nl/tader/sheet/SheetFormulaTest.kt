package nl.tader.sheet
import android.os.*
import android.view.*
import android.widget.*
import nl.tader.toolkit.*
import nl.tader.bridge.Engine
import org.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.util.Locale

@Implements(value=Engine::class,isInAndroidSdk=false)
class SheetFormulaEngineShadow {
 companion object {val requests=mutableListOf<JSONObject>()}
 @Implementation fun call(request:JSONObject,done:(Any?)->Unit,fail:(String)->Unit){
  requests+=request
  val value:Any=when(request.optString("op")){
   "calculate_many"->JSONObject().put("B1",JSONObject().put("v","TRUE").put("t","b")).put("B2",JSONObject().put("v","x2").put("t","s")).put("B3",JSONObject().put("v","46331").put("t","n")).put("B4",JSONObject().put("v","#WAARDE").put("t","e"))
   "save"->JSONObject().put("id",request.optLong("id",1)).put("title",request.optString("title"))
   else->JSONObject()
  }
  Handler(Looper.getMainLooper()).post{done(value)}
 }
}

/** Pure helpers: value display, hints and the function table (Robolectric only for Spannable). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class SheetFormulaLogicTest {
 private val nl=Locale.forLanguageTag("nl-NL")
 @Test fun literalKindsMatchEngineRules(){
  assertEquals("n",SheetValues.literalKind("12"));assertEquals("n",SheetValues.literalKind(" -1.5e3 "));assertEquals("n",SheetValues.literalKind("50%"))
  assertEquals("s",SheetValues.literalKind("'12"));assertEquals("s",SheetValues.literalKind("NaN"));assertEquals("s",SheetValues.literalKind("hallo"))
  assertEquals("b",SheetValues.literalKind("true"));assertEquals("b",SheetValues.literalKind("ONWAAR"));assertEquals("",SheetValues.literalKind(" "))
 }
 @Test fun valuesAreFormattedByTypeAndNumberFormat(){
  assertEquals("WAAR",SheetValues.format("TRUE","b","auto",nl));assertEquals("FALSE",SheetValues.format("FALSE","b","auto",Locale.ENGLISH))
  assertEquals("#WAARDE",SheetValues.format("#WAARDE","e","decimal",nl));assertEquals("12",SheetValues.format("12","s","decimal",nl))
  assertEquals("0.3",SheetValues.format("0.3","n","auto",nl));assertEquals("1.234,50",SheetValues.format("1234.5","n","decimal",nl))
  assertEquals("1,235",SheetValues.format("1234.5","n","integer",Locale.ENGLISH));assertEquals("25%",SheetValues.format("0.25","n","percent",Locale.ENGLISH))
  assertEquals("50%",SheetValues.format("50%","n","percent",Locale.ENGLISH))
  assertEquals("05-11-2026",SheetValues.format("46331","n","date",nl));assertEquals("05-11-2026 12:00",SheetValues.format("46331.5","n","date",nl))
  assertEquals("-1",SheetValues.format("-1","n","date",nl));assertEquals("1.235E+03",SheetValues.format("1234.5","n","scientific",Locale.ENGLISH))
 }
 @Test fun hintTokenCompletionAndOpenCall(){
  assertEquals("SU",FormulaHints.token("=SU",3));assertEquals("",FormulaHints.token("SU",2));assertEquals("",FormulaHints.token("=\"su",4));assertEquals("",FormulaHints.token("=1+2",4))
  assertEquals(listOf("SUM","SUMIF"),FormulaHints.completions("=A1+su",6).map{it.name})
  assertTrue(FormulaHints.completions("=A1",3).isEmpty())
  assertEquals("IF" to 2,FormulaHints.openCall("=IF(A1>2;\"a,b\";",15)!!.let{it.first.name to it.second})
  assertEquals("LEFT" to 0,FormulaHints.openCall("=IF(LEFT(A1",11)!!.let{it.first.name to it.second})
  assertEquals("IF" to 1,FormulaHints.openCall("=IF(LEFT(A1;2)=\"x\",",20)!!.let{it.first.name to it.second})
  assertNull(FormulaHints.openCall("=SUM(A1)",8));assertNull(FormulaHints.hint("=1+2",4))
  val syntax="IF(voorwaarde; dan; [anders])";assertEquals("dan",syntax.substring(FormulaHints.argumentSpan(syntax,1)!!))
  val sum="SUM(getal1; [getal2]; …)";assertEquals("[getal2]",sum.substring(FormulaHints.argumentSpan(sum,7)!!));assertNull(FormulaHints.argumentSpan("IF(a; b)",5))
  assertTrue(FormulaHints.hint("=IF(A1;",7).toString().startsWith("IF(voorwaarde"))
 }
 @Test fun referenceTableIsCompleteAndSearchable(){
  val names=FormulaReference.all.map{it.name};assertEquals(names.size,names.toSet().size)
  for(required in "SUM AVERAGE MIN MAX COUNT COUNTA COUNTBLANK COUNTIF SUMIF IF IFS IFERROR AND OR NOT ISBLANK ISNUMBER ISTEXT ISERROR INDIRECT ADDRESS INDEX MATCH VLOOKUP OFFSET ROW COLUMN LEN LEFT RIGHT MID UPPER LOWER TRIM CONCAT TEXT VALUE ROUND ABS INT MOD TODAY EXACT".split(" "))assertTrue(required,required in names)
  FormulaReference.all.forEach{assertTrue(it.name,it.syntax.startsWith(it.name+"("));assertTrue(it.name,it.example.startsWith("="));assertTrue(it.nl.isNotBlank()&&it.en.isNotBlank())}
  assertEquals("COUNT",FormulaReference.search("count").first().name);assertTrue(FormulaReference.search("zoekt").any{it.name=="VLOOKUP"});assertTrue(FormulaReference.search("looks up").any{it.name=="VLOOKUP"});assertEquals(FormulaReference.all,FormulaReference.search(""))
 }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27],shadows=[SheetFormulaEngineShadow::class],instrumentedPackages=["nl.tader.bridge"])
class SheetFormulaUiTest {
 private lateinit var activity:EpocActivity
 private lateinit var host:Host
 private class Host(override val activity:EpocActivity):EpocHost {var actions=listOf<EpocCommand>();override fun commands(items:List<EpocCommand>){actions=items};override fun open(app:EpocApp){};override fun activate(name:String){};override fun forgetDocument(id:Long){};override fun commandMenu(){}}
 private fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
 private fun idle()=Shadows.shadowOf(Looper.getMainLooper()).idle()
 private fun command(id:String)=host.actions.single{it.id==id}
 @Before fun setup(){activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();host=Host(activity);Ui.setLanguage(activity,"nl");UiStyle.set(activity,"light");SheetFormulaEngineShadow.requests.clear()}
 @After fun finish(){PopupRegistry.active().reversed().forEach{it.dismiss()};activity.finish();idle()}
 private fun root():View{val cells=JSONObject().put("B1","=A2>1").put("B2","=\"x\"&2").put("B3","=TODAY()").put("B4","=A1*2").put("C1","'12").put("C2","waar")
  val v=SheetApp(JSONObject().put("id",9).put("title","Formulas").put("body",JSONObject().put("cells",cells).put("formats",JSONObject().put("B3",JSONObject().put("number","date"))))).create(host);activity.setContentView(v);idle();return v}
 private fun workspace(v:View)=all(v).first{it.javaClass.simpleName=="SheetWorkspace"}
 private fun display(v:View,cell:String)=workspace(v).javaClass.getDeclaredMethod("display",String::class.java).apply{isAccessible=true}.invoke(workspace(v),cell) as String
 @Test fun typedResultsAreRequestedAndShownByType(){
  val v=root();assertTrue(SheetFormulaEngineShadow.requests.any{it.optString("op")=="calculate_many"&&it.optBoolean("typed")})
  assertEquals("WAAR",display(v,"B1"));assertEquals("x2",display(v,"B2"));assertEquals("05-11-2026",display(v,"B3"));assertEquals("#WAARDE",display(v,"B4"))
  assertEquals("12",display(v,"C1"));assertEquals("WAAR",display(v,"C2"))
 }
 @Test fun functionsCommandOpensSearchableListAndInsertsName(){
  val v=root();val c=command("sheet.functions");assertEquals("Invoegen",c.group);assertEquals("F1",c.shortcutLabel)
  c.action();idle();val d=PopupRegistry.active().last() as android.app.AlertDialog
  val search=all(d.window!!.decorView).filterIsInstance<EditText>().single();search.setText("vlook");idle()
  val list=all(d.window!!.decorView).filterIsInstance<ListView>().single();assertEquals(1,list.adapter.count);assertEquals("VLOOKUP",(list.adapter.getItem(0) as FormulaFunction).name)
  d.getButton(-1).performClick();idle();assertFalse(d.isShowing)
  val input=all(v).filterIsInstance<EditText>().single();assertEquals("=VLOOKUP(",input.text.toString());assertEquals(9,input.selectionStart)
 }
 @Test fun f1WhileEditingSeedsSearchAndReplacesPartialName(){
  val v=root();val input=all(v).filterIsInstance<EditText>().single();input.requestFocus();input.setText("=1+SU");input.setSelection(5);idle()
  val hint=all(v).filterIsInstance<TextView>().single{it.contentDescription=="Formulehulp"};assertEquals(View.VISIBLE,hint.visibility);assertTrue(hint.text.toString().startsWith("SUM("))
  input.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_F1));idle()
  val d=PopupRegistry.active().last() as android.app.AlertDialog;val search=all(d.window!!.decorView).filterIsInstance<EditText>().single();assertEquals("SU",search.text.toString())
  val list=all(d.window!!.decorView).filterIsInstance<ListView>().single();list.performItemClick(null,1,1);idle()
  assertEquals("=1+SUMIF(",input.text.toString());assertTrue(hint.text.toString().startsWith("SUMIF("))
 }
 @Test fun tabCompletesFunctionName(){
  val v=root();val input=all(v).filterIsInstance<EditText>().single();input.requestFocus();input.setText("=ROUN");input.setSelection(5);idle()
  input.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_TAB));input.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_TAB));idle()
  assertEquals("=ROUND(",input.text.toString())
 }
}
