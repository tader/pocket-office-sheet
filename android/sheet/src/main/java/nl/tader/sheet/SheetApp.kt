package nl.tader.sheet

import android.app.AlertDialog
import android.graphics.*
import android.graphics.drawable.Drawable
import android.text.InputType
import android.text.Editable
import android.text.TextWatcher
import android.view.*
import android.widget.*
import nl.tader.toolkit.*
import nl.tader.bridge.Engine
import org.json.*
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.*
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

private val SHEET_FILE_WORKER=Executors.newSingleThreadExecutor()

/** Lazy create, as in Word: a new worksheet reaches the store only after its first real change (every edit persists,
 *  which marks it stored) or an explicit Ctrl+S. An opened worksheet always saves. */
internal object SheetPersistence { fun shouldSave(stored:Boolean,user:Boolean)=stored||user }

class SheetApp(private val doc:JSONObject?=null):EpocApp {
 override val name="Sheet"
 override fun create(host:EpocHost):View {
  val sheet=SheetWorkspace(host,doc)
  host.commands(sheet.menuCommands())
  return host.shell(name,sheet,listOf("sheet.grid","sheet.go-to","sheet.sum","sheet.formula").map{sheet.command(it)},sheet)
 }
}

private class SheetWorkspace(val host:EpocHost,doc:JSONObject?):LinearLayout(host.activity),FeedbackContextProvider,AgentContextProvider,AgentDocumentEditor,SyncFlushProvider,DocumentMetadataConsumer,EpocCommandProvider,EpocStatusProvider{
 override fun documentRenamed(id:Long,title:String){if(this.id==id){this.title=title;savedBaseline.put("title",title)}}
 override fun flushForSync(){save()}
 private fun agentCells():JSONObject {val snapshot=JSONObject(cells.toString());if(editing){val value=input.text.toString();if(value.isEmpty())snapshot.remove(key)else snapshot.put(key,value)};return snapshot}
 override fun agentContext():JSONObject {
  val snapshot=agentCells();val complete=snapshot.toString().toByteArray(Charsets.UTF_8).size<=32768 && snapshot.keys().asSequence().all { k -> k.matches(Regex("[A-Z](?:[1-9]|[1-9][0-9]|100)")) && snapshot.opt(k) is String && snapshot.optString(k).toByteArray(Charsets.UTF_8).size<=8192 }
  val state=JSONObject().put("editing",editing).put("editorSession",editorIdentity).put("snapshotHash",agentSheetDigest(snapshot)).put("snapshotComplete",complete)
  if(complete)state.put("sheetCells",snapshot)
  return JSONObject().put("kind","sheet").put("label",title+" · "+key).put("refs",JSONObject().put("documentId",id).put("cell",key)).put("excerpt",input.text.toString().take(16000)).put("localState",state)
 }
 override fun validateAgentEdit(preview:JSONObject):String? {
  if(!isAttachedToWindow||preview.optString("operation")!="sheet.update"||preview.optLong("documentId",Long.MIN_VALUE)!=id||preview.optString("editorSession")!=editorIdentity)return "Het oorspronkelijke werkblad is niet meer actief."
  val snapshot=agentCells();if(preview.optString("snapshotHash")!=agentSheetDigest(snapshot))return "Het werkblad is gewijzigd; vraag een nieuw voorstel."
  val changes=preview.optJSONArray("changes")?:return "Ongeldig voorstel."
  if(changes.length()==0||changes.length()>50)return "Ongeldig voorstel."
  val seen=mutableSetOf<String>();for(i in 0 until changes.length()){val c=changes.optJSONObject(i)?:return "Ongeldig voorstel.";val name=c.optString("cell");if(!name.matches(Regex("[A-Z](?:[1-9]|[1-9][0-9]|100)"))||!seen.add(name)||snapshot.optString(name,"")!=c.optString("before"))return "Het werkblad is gewijzigd; vraag een nieuw voorstel."}
  return null
 }
 override fun applyAgentEdit(preview:JSONObject,done:(Boolean,String)->Unit){
  val error=validateAgentEdit(preview);if(error!=null){done(false,error);return}
  if(editing){val value=input.text.toString();editing=false;if(value.isEmpty())cells.remove(key)else cells.put(key,value)}
  val changes=preview.getJSONArray("changes");for(i in 0 until changes.length()){val change=changes.getJSONObject(i);val name=change.getString("cell");val value=change.getString("after");if(value.isEmpty())cells.remove(name)else cells.put(name,value)}
  sync();recalculate();grid.invalidate();persist(done={ok->done(ok,if(ok)"Wijzigingen opgeslagen." else "Opslaan mislukt; controleer het werkblad.")})
 }
 override fun feedbackContext()=JSONObject().put("documentId",id).put("cell",key).put("editing",editing)

 private val commands by lazy { listOf(
  EpocCommand("Bewaren",id="sheet.save",shortcutKey=KeyEvent.KEYCODE_S,shortcutLabel="Ctrl+S"){save(user=true)},
  EpocCommand("Nieuw bestand",id="sheet.new",shortcutKey=KeyEvent.KEYCODE_N,shortcutLabel="Ctrl+N",enabledNow={!switching}){switchTo(null)},
  EpocCommand("Openen",id="sheet.open",shortcutKey=KeyEvent.KEYCODE_O,shortcutLabel="Ctrl+O",enabledNow={!switching}){openStored()},
  EpocCommand("Excel exporteren…",id="sheet.export.xlsx",menuPath=listOf("Meer")){exportXlsx()},
  EpocCommand("PDF exporteren…",id="sheet.export.pdf",menuPath=listOf("Meer")){exportPdf()},
  EpocCommand("Cel bewerken",id="sheet.edit",group="Bewerken",shortcutLabel="F2 / Enter"){edit()},
  EpocCommand("Cel wissen",id="sheet.clear",group="Bewerken",shortcutLabel="Delete"){clear()},
  EpocCommand("Formule bewerken",id="sheet.formula",group="Bewerken"){editFormula()},
  EpocCommand("Ga naar cel…",id="sheet.go-to",group="Bewerken",menuPath=listOf("Zoeken")){goTo()},
  EpocCommand("Eerste cel",id="sheet.first",group="Bewerken",menuPath=listOf("Zoeken"),shortcutLabel="Ctrl+Home"){select(0,0)},
  EpocCommand("Werkblad",id="sheet.grid",group="Beeld"){focusGrid()},
  EpocCommand("Som invoegen",id="sheet.sum",group="Invoegen"){sum()},
  EpocCommand("Functies",id="sheet.functions",group="Invoegen",shortcutLabel="F1"){functions()},
  EpocCommand("Lettertype",id="sheet.format.font",group="Opmaak"){chooseFont()},
  EpocCommand("Getalnotatie",id="sheet.format.number",group="Opmaak"){chooseNumber()},
  EpocCommand("Uitlijning",id="sheet.format.align",group="Opmaak"){chooseAlignment()},
  EpocCommand("Celrand",id="sheet.format.border",group="Opmaak",checkedNow={format().optBoolean("border")}){chooseBorder()},
  EpocCommand("Celkleur",id="sheet.format.fill",group="Opmaak"){chooseFill()},
  EpocCommand("Kolombreedte…",id="sheet.format.column-width",group="Opmaak"){chooseColumnWidth()},
  EpocCommand("Lettergrootte",id="sheet.format.size",group="Opmaak"){chooseSize()},
  EpocCommand("Vet",id="sheet.format.bold",group="Opmaak",shortcutKey=KeyEvent.KEYCODE_B,shortcutLabel="Ctrl+B",checkedNow={format().optBoolean("bold")}){toggle("bold")},
  EpocCommand("Cursief",id="sheet.format.italic",group="Opmaak",shortcutKey=KeyEvent.KEYCODE_I,shortcutLabel="Ctrl+I",checkedNow={format().optBoolean("italic")}){toggle("italic")},
  EpocCommand("Onderstrepen",id="sheet.format.underline",group="Opmaak",shortcutKey=KeyEvent.KEYCODE_U,shortcutLabel="Ctrl+U",checkedNow={format().optBoolean("underline")}){toggle("underline")},
  EpocCommand("Grafiek",false,group="Beeld",id="sheet.chart"){},
  EpocCommand("Sorteren",false,group="Gegevens",id="sheet.sort"){},
  EpocCommand("Afdrukken",false,id="sheet.print"){}
 ) }
 private var switching=false
 private fun saveBeforeSwitch(finish:()->Unit){
  commit()
  if(!stored){finish();return}
  persist(explicit=true,done={ok->if(ok){if(editing)saveBeforeSwitch(finish)else finish()}else switching=false})
 }
 private fun switchTo(document:JSONObject?){
  if(switching)return
  switching=true
  saveBeforeSwitch{
   if(isAttachedToWindow)host.open(SheetApp(document))
   switching=false
  }
 }
 private fun openStored(){
  if(switching)return
  switching=true
  engine.call(JSONObject().put("op","system_list"),{value->
   switching=false
   if(!isAttachedToWindow)return@call
   val items=(value as JSONArray).let{a->(0 until a.length()).map{a.getJSONObject(it)}}
   fun path(key:String):String{
    val names=mutableListOf<String>();val seen=mutableSetOf<String>();var current=key
    while(current.isNotEmpty()&&seen.add(current)){val folder=items.firstOrNull{it.optString("key")==current}?:break;names.add(0,folder.optString("name"));current=folder.optString("parent")}
    return names.joinToString("/")
   }
   val choices=items.filter{it.optJSONObject("document")?.optString("kind")=="sheet"}.map{item->
    DocumentChoice(item.getJSONObject("document").getLong("id"),item.optString("name"),path(item.optString("parent")))
   }
   DocumentChooser.show(context,choices){selected->
    if(selected==id){grid.requestFocus();return@show}
    switching=true
    engine.call(JSONObject().put("op","get").put("id",selected),{loaded->
     switching=false
     if(!isAttachedToWindow)return@call
     val document=loaded as?JSONObject
     if(document?.optString("kind")!="sheet")host.error("Niet gevonden")else switchTo(document)
    },{message->switching=false;host.error(message)})
   }
  },{message->switching=false;host.error(message)})
 }
 override fun menuCommands()=commands
 fun command(id:String)=commands.single{it.id==id}
 override fun statusText():CharSequence=OfficeUpdates.status()
 private fun exportXlsx(){
  commit()
  val cellSnapshot=JSONObject(cells.toString());val formatSnapshot=JSONObject(formats.toString());val widthSnapshot=JSONObject(columnWidths.toString())
  val launched=OfficeFilePicker.create(host.activity,"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",title+".xlsx"){uri->
   if(uri!=null){
    val progress="sheet-xlsx-export-${java.util.UUID.randomUUID()}";EpocNotifications.progress(context,progress,Ui.text("Excel exporteren…"),app="Sheet")
    val main=Handler(Looper.getMainLooper())
    SHEET_FILE_WORKER.execute{try{
     val stream=host.activity.contentResolver.openOutputStream(uri,"wt")?:throw IllegalArgumentException("no output")
     stream.use{SheetXlsx.write(cellSnapshot,formatSnapshot,widthSnapshot,it)}
     main.post{EpocNotifications.completeProgress(context,progress,"Sheet")}
    }catch(_:Exception){main.post{EpocNotifications.completeProgress(context,progress,"Sheet");host.error("Excel exporteren is mislukt; controleer het doelbestand.")}}}
   }
  }
  if(!launched)host.error("Bestandskiezer openen is mislukt.")
 }
 private fun exportPdf(){
  commit()
  val cellSnapshot=JSONObject(cells.toString());val formatSnapshot=JSONObject(formats.toString());val widthSnapshot=JSONObject(columnWidths.toString());val exportTitle=title;val exportLocale=Ui.locale()
  val launched=OfficeFilePicker.create(host.activity,"application/pdf",exportTitle+".pdf"){uri->if(uri!=null){
   val progress="sheet-pdf-export-${java.util.UUID.randomUUID()}";EpocNotifications.progress(context,progress,Ui.text("PDF exporteren…"),app="Sheet")
   engine.call(JSONObject().put("op","calculate_many").put("typed",true).put("cells",cellSnapshot),{value->
    val calculations=value as JSONObject;val main=Handler(Looper.getMainLooper())
    SHEET_FILE_WORKER.execute{try{
     val stream=host.activity.contentResolver.openOutputStream(uri,"wt")?:throw IllegalArgumentException("no output")
     stream.use{SheetPdf.write(exportTitle,cellSnapshot,formatSnapshot,widthSnapshot,calculations,exportLocale,it)}
     main.post{EpocNotifications.completeProgress(context,progress,"Sheet")}
    }catch(_:Exception){main.post{EpocNotifications.completeProgress(context,progress,"Sheet");host.error("PDF exporteren is mislukt; controleer het doelbestand.")}}}
   },{error->EpocNotifications.completeProgress(context,progress,"Sheet");host.error(error)})
  }}
  if(!launched)host.error("Bestandskiezer openen is mislukt.")
 }
 private fun chooseFont(){commit();choose("Lettertype",arrayOf("Sans","Serif","Mono")){setFormat("font",arrayOf("sans-serif","serif","monospace")[it])}}
 private fun chooseSize(){commit();choose("Lettergrootte",arrayOf("10 pt","12 pt","14 pt","16 pt","18 pt","24 pt")){setFormat("size",intArrayOf(10,12,14,16,18,24)[it])}}
 private fun chooseAlignment(){commit();choose("Uitlijning",arrayOf("Automatisch","Links","Midden","Rechts")){setFormat("align",arrayOf("auto","left","center","right")[it])}}
 private fun chooseBorder(){commit();choose("Celrand",arrayOf("Geen extra rand","Zwarte rand")){setFormat("border",it==1)}}
 private fun chooseFill(){commit();choose("Celkleur",arrayOf("Papier","Lichtgroen","Lichtgeel","Lichtblauw")){setFormat("fill",intArrayOf(paper,0xffd9e3cd.toInt(),0xfff6ebbd.toInt(),0xffd9e9ee.toInt())[it])}}
 private fun chooseNumber(){commit();EpocDialogBuilder(context).titleUi("Getalnotatie").itemsUi({arrayOf(Ui.text("Automatisch"),Ui.text("Twee decimalen"),tr("Geheel getal","Integer"),Ui.text("Euro"),Ui.text("Percentage"),tr("Datum","Date"),tr("Wetenschappelijk","Scientific"))}){_,n->setFormat("number",NUMBER_FORMATS[n])}.negativeUi("Annuleren",null).showUi()}

 val engine=Engine(context)
 private var id=doc?.optLong("id")?:Engine.nextId()
 private var title=doc?.optString("title")?:Ui.text("Nieuw werkblad")
 /** False for a new worksheet until a cell or format changes or the user saves: switching apps must not create an empty "Nieuw werkblad". */
 private var stored=doc!=null
 private val body=JSONObject(doc?.optJSONObject("body")?.toString()?:"{}")
 private val editorIdentity=java.util.UUID.randomUUID().toString()
 private var savedBaseline=JSONObject().put("title",title).put("body",JSONObject(body.toString()))
 val cells=body.optJSONObject("cells")?:JSONObject()
 val formats=body.optJSONObject("formats")?:JSONObject()
 private val columnWidths=body.optJSONObject("columnWidths")?:JSONObject()
 fun columnWidth(column:Int,default:Float):Float=columnWidths.optDouble(('A'.code+column).toChar().toString(),Double.NaN).takeIf{it.isFinite()}?.toFloat()?.coerceIn(40f,600f)?.times(resources.displayMetrics.density)?:default
 fun setColumnWidth(column:Int,widthDp:Float){columnWidths.put(('A'.code+column).toChar().toString(),widthDp.coerceIn(40f,600f).roundToInt());body.put("columnWidths",columnWidths);persist();grid.ensureVisible();grid.invalidate()}
 private fun chooseColumnWidth(){commit();val field=EditText(context).apply{inputType=InputType.TYPE_CLASS_NUMBER;setSingleLine(true);setText((grid.widthFor(column)/resources.displayMetrics.density).roundToInt().toString());selectAll();descriptionUi("Kolombreedte")};val dialog=EpocDialogBuilder(context).titleUi("Kolombreedte (40–600)").setView(field).negativeUi("Annuleren",null).positiveUi("OK",null).createUi();dialog.setOnShowListener{dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{val value=field.text.toString().toIntOrNull();if(value==null||value !in 40..600)field.errorUi("Gebruik een waarde van 40 t/m 600")else{dialog.dismiss();setColumnWidth(column,value.toFloat());grid.requestFocus()}}};dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);dialog.showUi()}
 var results=JSONObject();private set
 var column=0;private set
 var row=0;private set
 private var anchorColumn=0
 private var anchorRow=0
 private var selectionMode="cells"
 val selectionLeft get()=if(selectionMode=="row")0 else min(anchorColumn,column)
 val selectionRight get()=if(selectionMode=="row")25 else max(anchorColumn,column)
 val selectionTop get()=if(selectionMode=="column")0 else min(anchorRow,row)
 val selectionBottom get()=if(selectionMode=="column")99 else max(anchorRow,row)
 val selectionAddress get()=if(selectionLeft==selectionRight&&selectionTop==selectionBottom)key else "${('A'.code+selectionLeft).toChar()}${selectionTop+1}:${('A'.code+selectionRight).toChar()}${selectionBottom+1}"
 fun selected(c:Int,r:Int)=c in selectionLeft..selectionRight&&r in selectionTop..selectionBottom
 val key:String get()="${('A'.code+column).toChar()}${row+1}"
 private var editing=false
 private var changing=false
 private var revision=0
 val paper get()=UiStyle.current().paper
 val ink get()=UiStyle.current().ink
 val grid=SheetGrid(this)
 private val address=TextView(context)
 private val input=object:EditText(context){
  var moved:(()->Unit)?=null
  override fun onSelectionChanged(start:Int,end:Int){super.onSelectionChanged(start,end);moved?.invoke()}
  override fun onKeyPreIme(code:Int,event:KeyEvent):Boolean{
   if(code==KeyEvent.KEYCODE_ESCAPE){if(event.action==KeyEvent.ACTION_DOWN)cancel();return true}
   return super.onKeyPreIme(code,event)
  }
 }
 /** Formula hint line under the input: matching functions or the syntax of the open call. */
 private val hint=TextView(context).apply{textSize=12f;setSingleLine(true);ellipsize=android.text.TextUtils.TruncateAt.END;setPadding(dp(6),dp(2),dp(6),dp(2));visibility=View.GONE;descriptionUi("Formulehulp")}
 private val tools=mutableMapOf<String,TextView>()
 private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
 private fun frame(right:Boolean=true)=object:Drawable(){
  private val paint=Paint()
  override fun draw(c:Canvas){paint.color=UiStyle.current().surface;c.drawRect(bounds,paint);paint.color=UiStyle.current().border;c.drawRect(bounds.left.toFloat(),(bounds.bottom-dp(1)).toFloat(),bounds.right.toFloat(),bounds.bottom.toFloat(),paint);if(right)c.drawRect((bounds.right-dp(1)).toFloat(),bounds.top.toFloat(),bounds.right.toFloat(),bounds.bottom.toFloat(),paint)}
  override fun setAlpha(alpha:Int){};override fun setColorFilter(filter:ColorFilter?){}
  @Suppress("DEPRECATION") override fun getOpacity()=PixelFormat.OPAQUE
 }
 init {
  tag=DocumentSession(id);orientation=VERTICAL;setBackgroundColor(paper)
  val bar=LinearLayout(context)
  fun tool(id:String,label:String,width:Int){
   val command=command(when(id){"sum"->"sheet.sum";"formula"->"sheet.formula";else->"sheet.format.$id"})
   val view=NativeToolbar.selector(context,command){tools[id]?.text?:Ui.text(label)}.apply{gravity=Gravity.CENTER;textSize=15f;setPadding(dp(4),0,dp(4),0);isFocusable=true}
   tools[id]=view;bar.addView(view,LayoutParams(dp(width),dp(36),width.toFloat()))
  }
  tool("font","Sans ▾",148);tools["font"]!!.gravity=Gravity.START or Gravity.CENTER_VERTICAL
  tool("size","12 pt ▾",76)
  tool("bold","B",36);tools["bold"]!!.setTypeface(null,Typeface.BOLD)
  tool("italic","I",36);tools["italic"]!!.setTypeface(null,Typeface.ITALIC)
  tool("underline","U",36);tools["underline"]!!.paintFlags=tools["underline"]!!.paintFlags or Paint.UNDERLINE_TEXT_FLAG
  tool("align","≡ ▾",58);tool("border","▦ ▾",54);tool("fill","□ ▾",54);tool("number","123 ▾",62)
  tool("sum","Σ",36);tool("formula","f(x)",46)
  val scroll=HorizontalScrollView(context).apply{tag=TOP_TOOLBAR;isHorizontalScrollBarEnabled=false;isFillViewport=true;addView(bar)}
  addView(scroll,LayoutParams(-1,dp(36)))
  val formula=object:LinearLayout(context){
   private val line=Paint()
   override fun dispatchDraw(c:Canvas){super.dispatchDraw(c);line.color=UiStyle.current().border;c.drawRect(0f,(height-dp(1)).toFloat(),width.toFloat(),height.toFloat(),line)}
  }
  formula.addView(address.apply{gravity=Gravity.CENTER;textSize=15f;setTextColor(ink);background=frame();descriptionUi("Celadres");setOnClickListener{goTo()}},LayoutParams(dp(95),dp(29)))
  formula.addView(input.apply{
   textSize=15f;setTextColor(ink);setSingleLine(true);includeFontPadding=false
   inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
   imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_DONE or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
   setPadding(dp(4),0,dp(4),0);background=frame(false);descriptionUi("Celinhoud")
   addTextChangedListener(object:TextWatcher{
    override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
    override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){if(!changing)editing=true}
    override fun afterTextChanged(s:Editable?){updateHint()}
   })
   setOnFocusChangeListener{_,focused->if(!changing){if(focused)editing=true else if(editing)commit()};updateHint()}
   setOnKeyListener{_,code,e->
    if(code==KeyEvent.KEYCODE_F1){if(e.action==KeyEvent.ACTION_DOWN&&e.repeatCount==0)functions();true}
    else if(code==KeyEvent.KEYCODE_TAB&&!e.isShiftPressed&&FormulaHints.completions(text.toString(),selectionStart).isNotEmpty()){if(e.action==KeyEvent.ACTION_DOWN)insertFunction(FormulaHints.completions(text.toString(),selectionStart)[0].name);true}
    else if(code in listOf(KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_NUMPAD_ENTER,KeyEvent.KEYCODE_TAB,KeyEvent.KEYCODE_ESCAPE)){
     if(e.action==KeyEvent.ACTION_DOWN)when(code){
      KeyEvent.KEYCODE_ESCAPE->cancel()
      KeyEvent.KEYCODE_TAB->{commit();select(column+if(e.isShiftPressed)-1 else 1,row)}
      else->{commit();select(column,row+if(e.isShiftPressed)-1 else 1)}
     };true
    }else false
   }
   setOnEditorActionListener{_,_,_->commit();select(column,row+1);true}
   moved={updateHint()}
  },LayoutParams(0,dp(29),1f))
  addView(formula,LayoutParams(-1,-2));addView(hint,LayoutParams(-1,-2));addView(ContentZoom(context,"Sheet",grid),LayoutParams(-1,0,1f))
  sync();recalculate();Ui.watch(this,"sheet-locale"){updateTools();grid.invalidate()};UiStyle.watch(this,"sheet-theme"){setBackgroundColor(paper);address.setTextColor(ink);input.setTextColor(ink);hint.setTextColor(ink);hint.setBackgroundColor(UiStyle.current().surface);address.background?.invalidateSelf();input.background?.invalidateSelf();grid.setBackgroundColor(paper);grid.invalidate();NativeToolbar.refresh(bar)}
 }
 override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
  super.onSizeChanged(w,h,oldw,oldh)
  post{address.layoutParams=address.layoutParams.apply{width=(dp(34)+(w-dp(34))/6f).toInt()}}
 }
 override fun onAttachedToWindow(){super.onAttachedToWindow();grid.post{grid.requestFocus()}}
 fun format():JSONObject=formats.optJSONObject(key)?:JSONObject()
 private fun choose(title:String,labels:Array<String>,apply:(Int)->Unit){EpocDialogBuilder(context).titleUi(title).itemsUi(labels){_,n->apply(n)}.negativeUi("Annuleren",null).showUi()}
 private fun persist(explicit:Boolean=false,done:((Boolean)->Unit)?=null){stored=true;body.put("cells",JSONObject(cells.toString())).put("formats",JSONObject(formats.toString()));val snapshot=JSONObject(body.toString());engine.call(JSONObject().put("op","save").put("id",id).put("kind","sheet").put("title",title).put("baseline",JSONObject(savedBaseline.toString())).put("editor",editorIdentity).put("body",snapshot),{val result=it as JSONObject;id=result.getLong("id");title=result.getString("title");tag=DocumentSession(id);savedBaseline=JSONObject().put("title",title).put("body",JSONObject(snapshot.toString()));if(explicit)engine.call(JSONObject().put("op","office_flush").put("documentId",id));if(result.optBoolean("conflict"))EpocNotifications.show(context,Ui.text("Beide versies bewaard: conflict lokaal"),persistent=true,app="Sheet");done?.invoke(!result.optBoolean("conflict"))},{host.error(it);done?.invoke(false)})}
 /** [user]: Ctrl+S / Bewaren. A sync flush on an app switch passes false and skips an untouched new worksheet. */
 fun save(user:Boolean=false){commit();if(!SheetPersistence.shouldSave(stored,user))return;persist(explicit=true)}
 fun commit(){if(!editing)return;editing=false;val value=input.text.toString();if(value==cells.optString(key))return;if(value.isEmpty())cells.remove(key)else cells.put(key,value);persist();recalculate();grid.invalidate()}
 private fun cancel(){editing=false;sync();grid.requestFocus();updateHint()}
 fun focusGrid(){commit();grid.requestFocus()}
 fun select(c:Int,r:Int,extend:Boolean=false){commit();column=c.coerceIn(0,25);row=r.coerceIn(0,99);selectionMode="cells";if(!extend){anchorColumn=column;anchorRow=row};sync();grid.ensureVisible();grid.requestFocus();grid.invalidate()}
 fun selectColumn(c:Int){commit();column=c.coerceIn(0,25);anchorColumn=column;anchorRow=row;selectionMode="column";sync();grid.requestFocus();grid.invalidate()}
 fun selectRow(r:Int){commit();row=r.coerceIn(0,99);anchorColumn=column;anchorRow=row;selectionMode="row";sync();grid.requestFocus();grid.invalidate()}
 fun edit(seed:String?=null){if(!editing){changing=true;input.setText(seed?:cells.optString(key));changing=false};editing=true;input.requestFocus();input.setSelection(input.text.length)}
 fun editFormula(){commit();edit(cells.optString(key).takeIf{it.startsWith("=")}?:"=")}
 /** Extra › Functies / F1: searchable function reference, seeded with the name being typed. */
 fun functions(){val query=if(editing)FormulaHints.token(input.text.toString(),input.selectionStart)else "";FormulaReferenceDialog(context,query){insertFunction(it)}.show()}
 /** Inserts "NAME(" at the cursor, replacing a partly typed name; starts a formula when needed. */
 fun insertFunction(name:String){
  val current=if(editing)input.text.toString()else cells.optString(key);val formula=current.startsWith("=")
  val text=if(formula)current else "=";val cursor=if(editing&&formula)input.selectionStart.coerceIn(1,text.length)else text.length
  val token=FormulaHints.token(text,cursor);val start=if(token.isNotEmpty()&&name.startsWith(token.uppercase(Locale.ROOT)))cursor-token.length else cursor
  val next=text.substring(0,start)+name+"("+text.substring(cursor)
  changing=true;input.setText(next);changing=false;editing=true;input.requestFocus();input.setSelection(start+name.length+1);updateHint()
  input.post{if(editing){input.requestFocus();updateHint()}}
 }
 private fun updateHint(){val show=editing&&input.hasFocus()&&input.text.startsWith("=");val text=if(show)FormulaHints.hint(input.text.toString(),input.selectionStart)else null;hint.text=text?:"";hint.visibility=if(text==null)View.GONE else View.VISIBLE}
 fun clear(){editing=false;cells.remove(key);sync();persist();recalculate();grid.invalidate()}
 fun toggle(name:String){commit();setFormat(name,!format().optBoolean(name))}
 private fun setFormat(name:String,value:Any){commit();for(r in selectionTop..selectionBottom)for(c in selectionLeft..selectionRight){val cell="${('A'.code+c).toChar()}${r+1}";val style=formats.optJSONObject(cell)?:JSONObject();style.put(name,value);formats.put(cell,style)};persist();sync();grid.requestFocus();grid.invalidate()}
 fun sum(){commit();if(row==0){host.error("Selecteer een cel onder de getallen die je wilt optellen.");return};val letter=('A'.code+column).toChar();cells.put(key,"=SUM(${letter}1:${letter}$row)");sync();persist();recalculate();grid.requestFocus()}
 fun goTo(){commit();val field=EditText(context).apply{setSingleLine(true);setText(key);selectAll();descriptionUi("Ga naar cel")};val dialog=EpocDialogBuilder(context).titleUi("Ga naar cel (A1–Z100)").setView(field).negativeUi("Annuleren",null).positiveUi("OK",null).createUi();dialog.setOnShowListener{dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{val match=Regex("([A-Z])([1-9][0-9]?)|([A-Z])(100)").matchEntire(field.text.toString().trim().uppercase(Locale.ROOT));if(match==null)field.errorUi("Gebruik A1 t/m Z100")else{val value=match.value;dialog.dismiss();select(value[0]-'A',value.drop(1).toInt()-1)}}};dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);dialog.showUi()}
 private fun sync(){
  changing=true;address.text=selectionAddress;input.setText(cells.optString(key));changing=false
  updateTools()
 }
 private fun updateTools(){
  val f=format();tools["font"]?.text=(when(f.optString("font","sans-serif")){"serif"->"Serif";"monospace"->"Mono";else->"Sans"})+" ▾";tools["size"]?.text="${f.optInt("size",12)} pt ▾"
  for(name in listOf("bold","italic","underline"))tools[name]?.apply{isSelected=f.optBoolean(name)};tools.values.forEach{NativeToolbar.refresh(it)}
 }
 private fun recalculate(){val version=++revision;val snapshot=JSONObject(cells.toString());engine.call(JSONObject().put("op","calculate_many").put("typed",true).put("cells",snapshot),{if(version==revision){results=it as JSONObject;grid.invalidate()}},{host.error(it)})}
 /** Value type of a cell: "n" number, "s" text, "b" boolean, "e" error, "" empty or pending. */
 fun kind(cell:String):String{val raw=cells.optString(cell);if(raw.startsWith("="))return results.optJSONObject(cell)?.optString("t")?:"";return SheetValues.literalKind(raw)}
 fun display(cell:String):String {val raw=cells.optString(cell)
  val value=if(raw.startsWith("="))results.optJSONObject(cell)?.optString("v")?:"…" else raw.removePrefix("'")
  return SheetValues.format(value,kind(cell),formats.optJSONObject(cell)?.optString("number")?:"auto",Ui.locale())
 }
}

private val NUMBER_FORMATS=arrayOf("auto","decimal","integer","euro","percent","date","scientific")

/** Display rules for typed cell values (pure; unit-tested). */
internal object SheetValues {
 private val number=Regex("[+-]?(\\d+\\.?\\d*|\\.\\d+)([eE][+-]?\\d+)?%?")
 /** Type of a literal (non-formula) cell, matching the Rust engine's literal rules. */
 fun literalKind(raw:String):String{val t=raw.trim();return when{t.isEmpty()->"";raw.startsWith("'")->"s";number.matches(t)->"n";t.uppercase(Locale.ROOT) in listOf("TRUE","FALSE","WAAR","ONWAAR")->"b";else->"s"}}
 /** Formats [value] (engine text) of [kind] with a number format id; text and errors pass through. */
 fun format(value:String,kind:String,style:String,locale:Locale):String{
  if(kind=="b")return when(value.uppercase(Locale.ROOT)){"TRUE","WAAR"->if(locale.language=="nl")"WAAR" else "TRUE";else->if(locale.language=="nl")"ONWAAR" else "FALSE"}
  if(kind!="n")return value
  val n=(if(value.endsWith("%"))value.dropLast(1).toDoubleOrNull()?.div(100) else value.toDoubleOrNull())?:return value
  return when(style){
   "decimal"->NumberFormat.getNumberInstance(locale).apply{minimumFractionDigits=2;maximumFractionDigits=2}.format(n)
   "integer"->NumberFormat.getNumberInstance(locale).apply{maximumFractionDigits=0;roundingMode=java.math.RoundingMode.HALF_UP}.format(n)
   "euro"->NumberFormat.getCurrencyInstance(locale).apply{currency=java.util.Currency.getInstance("EUR")}.format(n)
   "percent"->NumberFormat.getPercentInstance(locale).apply{maximumFractionDigits=1}.format(n)
   "date"->if(n<0||n>=2958466)value else{val day=java.time.LocalDate.of(1899,12,30).plusDays(floor(n).toLong());val seconds=((n-floor(n))*86400).roundToLong();val date=day.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.SHORT).withLocale(locale));if(seconds==0L)date else date+" "+java.time.LocalTime.ofSecondOfDay(seconds.coerceAtMost(86399)).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm",locale))}
   "scientific"->String.format(locale,"%.3E",n)
   else->value
  }
 }
}

/** Draws only visible cells; no View or Button is allocated for each sheet cell. */
private class SheetGrid(val sheet:SheetWorkspace):View(sheet.context){
 private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
 private val density=resources.displayMetrics.density
 private fun dp(n:Float)=n*density
 private val heading=dp(27f)
 private val gutter=dp(34f)
 private val rowHeight=dp(29f)
 private var cellWidth=dp(120f)
 private var offsetX=0f
 private var offsetY=0f
 private var downX=0f;private var downY=0f;private var startX=0f;private var startY=0f;private var dragged=false
 private var lastTapKey="";private var lastTapTime=0L
 private var resizing=-1;private var resizeStart=0f;private var resizePreview=0f
 fun widthFor(c:Int)=if(c==resizing&&dragged)resizePreview else sheet.columnWidth(c,cellWidth)
 private fun columnX(c:Int)=(0 until c).sumOf{widthFor(it).toDouble()}.toFloat()
 private fun columnAt(x:Float):Int{var right=0f;for(c in 0..25){right+=widthFor(c);if(x<right)return c};return 25}
 private var accent=0
 init{isFocusable=true;isFocusableInTouchMode=true;tag="sheet-grid";setBackgroundColor(sheet.paper)}
 override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){cellWidth=((w*scaleX-gutter)/6f).coerceAtLeast(dp(88f));ensureVisible()}
 private fun clamp(){offsetX=offsetX.coerceIn(0f,max(0f,columnX(26)-(width-gutter)));offsetY=offsetY.coerceIn(0f,max(0f,100*rowHeight-(height-heading)))}
 fun ensureVisible(){if(width==0)return;val x=columnX(sheet.column);val cw=widthFor(sheet.column);val y=sheet.row*rowHeight;if(x<offsetX)offsetX=x;if(x+cw>offsetX+width-gutter)offsetX=x+cw-width+gutter;if(y<offsetY)offsetY=y;if(y+rowHeight>offsetY+height-heading)offsetY=y+rowHeight-height+heading;clamp()}
 override fun onKeyDown(code:Int,e:KeyEvent):Boolean {
  if(code==KeyEvent.KEYCODE_SPACE&&e.isCtrlPressed&&!e.isAltPressed){sheet.selectColumn(sheet.column);return true}
  if(code==KeyEvent.KEYCODE_SPACE&&e.isShiftPressed&&!e.isCtrlPressed&&!e.isAltPressed){sheet.selectRow(sheet.row);return true}
  if(e.isCtrlPressed&&code==KeyEvent.KEYCODE_MOVE_HOME){sheet.select(0,0);return true}
  if(e.isCtrlPressed||e.isAltPressed||e.isMetaPressed)return super.onKeyDown(code,e)
  when(code){
   KeyEvent.KEYCODE_DPAD_LEFT->sheet.select(sheet.column-1,sheet.row,e.isShiftPressed)
   KeyEvent.KEYCODE_DPAD_RIGHT->sheet.select(sheet.column+1,sheet.row,e.isShiftPressed)
   KeyEvent.KEYCODE_DPAD_UP->sheet.select(sheet.column,sheet.row-1,e.isShiftPressed)
   KeyEvent.KEYCODE_DPAD_DOWN->sheet.select(sheet.column,sheet.row+1,e.isShiftPressed)
   KeyEvent.KEYCODE_TAB->sheet.select(sheet.column+if(e.isShiftPressed)-1 else 1,sheet.row)
   KeyEvent.KEYCODE_PAGE_DOWN->sheet.select(sheet.column,sheet.row+max(1,((height-heading)/rowHeight).toInt()-1))
   KeyEvent.KEYCODE_PAGE_UP->sheet.select(sheet.column,sheet.row-max(1,((height-heading)/rowHeight).toInt()-1))
   KeyEvent.KEYCODE_MOVE_HOME->sheet.select(0,sheet.row)
   KeyEvent.KEYCODE_F1->sheet.functions()
   KeyEvent.KEYCODE_F2,KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_NUMPAD_ENTER->sheet.edit()
   KeyEvent.KEYCODE_DEL,KeyEvent.KEYCODE_FORWARD_DEL->sheet.clear()
   else->{val unicode=e.unicodeChar;if(unicode and KeyCharacterMap.COMBINING_ACCENT!=0){accent=unicode and KeyCharacterMap.COMBINING_ACCENT_MASK;return true};if(unicode==0||Character.isISOControl(unicode))return super.onKeyDown(code,e);val combined=if(accent!=0)KeyCharacterMap.getDeadChar(accent,unicode)else 0;val value=if(combined!=0)String(Character.toChars(combined))else (if(accent!=0)String(Character.toChars(accent))else "")+String(Character.toChars(unicode));accent=0;sheet.edit(value)}
  };return true
 }
 override fun onTouchEvent(e:MotionEvent):Boolean {
  when(e.action){
   MotionEvent.ACTION_DOWN->{downX=e.x;downY=e.y;startX=offsetX;startY=offsetY;dragged=false;resizing=-1;if(e.y<heading&&e.x>=gutter){val position=e.x-gutter+offsetX;val c=(0..25).minByOrNull{abs(position-columnX(it+1))}?:-1;if(c>=0&&abs(position-columnX(c+1))<=dp(12f)){resizeStart=widthFor(c);resizePreview=resizeStart;resizing=c}};return true}
   MotionEvent.ACTION_MOVE->{if(resizing>=0){if(abs(e.x-downX)>ViewConfiguration.get(context).scaledTouchSlop)dragged=true;if(dragged){resizePreview=(resizeStart+e.x-downX).coerceIn(dp(40f),dp(600f));clamp();invalidate()};return true};if(abs(e.x-downX)+abs(e.y-downY)>ViewConfiguration.get(context).scaledTouchSlop)dragged=true;if(dragged){offsetX=startX+downX-e.x;offsetY=startY+downY-e.y;clamp();invalidate()};return true}
   MotionEvent.ACTION_UP->{if(resizing>=0){if(dragged)sheet.setColumnWidth(resizing,(resizeStart+e.x-downX)/density);resizing=-1;performClick();return true};if(!dragged&&e.x>=gutter&&e.y<heading){sheet.selectColumn(columnAt(e.x-gutter+offsetX));performClick();return true};if(!dragged&&e.x<gutter&&e.y>=heading){sheet.selectRow(((e.y-heading+offsetY)/rowHeight).toInt());performClick();return true};if(!dragged&&e.x>=gutter&&e.y>=heading){val col=columnAt(e.x-gutter+offsetX);val row=((e.y-heading+offsetY)/rowHeight).toInt().coerceIn(0,99);val cell="${('A'.code+col).toChar()}${row+1}";val twice=cell==lastTapKey&&e.eventTime-lastTapTime<450;sheet.select(col,row,e.metaState and KeyEvent.META_SHIFT_ON!=0);if(twice&&e.metaState and KeyEvent.META_SHIFT_ON==0)sheet.edit();lastTapKey=cell;lastTapTime=e.eventTime};performClick();return true}
   MotionEvent.ACTION_CANCEL->{resizing=-1;dragged=false;clamp();invalidate();return true}
  };return true
 }
 override fun performClick():Boolean{super.performClick();return true}
 override fun onDraw(canvas:Canvas){
  super.onDraw(canvas)
  val firstCol=columnAt(offsetX);val lastCol=columnAt(offsetX+width-gutter)
  val firstRow=(offsetY/rowHeight).toInt();val lastRow=min(99,((offsetY+height-heading)/rowHeight).toInt())
  canvas.save();canvas.clipRect(gutter,heading,width.toFloat(),height.toFloat())
  for(r in firstRow..lastRow)for(c in firstCol..lastCol){val key="${('A'.code+c).toChar()}${r+1}";val x=gutter+columnX(c)-offsetX;val cellWidth=widthFor(c);val y=heading+r*rowHeight-offsetY;val style=sheet.formats.optJSONObject(key)
   paint.style=Paint.Style.FILL;paint.color=style?.optInt("fill",sheet.paper)?:sheet.paper;canvas.drawRect(x,y,x+cellWidth,y+rowHeight,paint)
   if(sheet.selected(c,r)&&(sheet.selectionLeft!=sheet.selectionRight||sheet.selectionTop!=sheet.selectionBottom)){paint.color=UiStyle.current().selection;paint.alpha=90;canvas.drawRect(x,y,x+cellWidth,y+rowHeight,paint);paint.alpha=255}
   paint.style=Paint.Style.STROKE;paint.strokeWidth=dp(if(style?.optBoolean("border")==true)1f else .5f);paint.color=if(style?.optBoolean("border")==true)Color.BLACK else UiStyle.current().border;canvas.drawRect(x,y,x+cellWidth,y+rowHeight,paint)
   val value=sheet.display(key);if(value.isNotEmpty()){
    paint.style=Paint.Style.FILL;paint.color=sheet.ink;paint.textSize=(style?.optInt("size",12)?:12)*resources.displayMetrics.scaledDensity
    val flags=(if(style?.optBoolean("bold")==true)Typeface.BOLD else 0) or (if(style?.optBoolean("italic")==true)Typeface.ITALIC else 0)
    paint.typeface=Typeface.create(style?.optString("font","sans-serif")?:"sans-serif",flags);paint.isUnderlineText=style?.optBoolean("underline")==true
    val kind=sheet.kind(key)
    val align=style?.optString("align","auto")?:"auto";paint.textAlign=when{align=="center"||(align=="auto"&&(kind=="b"||kind=="e"))->Paint.Align.CENTER;align=="right"||(align=="auto"&&kind=="n")->Paint.Align.RIGHT;else->Paint.Align.LEFT}
    val tx=when(paint.textAlign){Paint.Align.RIGHT->x+cellWidth-dp(5f);Paint.Align.CENTER->x+cellWidth/2;else->x+dp(5f)}
    canvas.save();canvas.clipRect(x+dp(2f),y+dp(1f),x+cellWidth-dp(2f),y+rowHeight-dp(1f));val baseline=y+rowHeight/2-(paint.ascent()+paint.descent())/2;canvas.drawText(value,tx,baseline,paint);canvas.restore();paint.isUnderlineText=false
   }
  }
  paint.color=UiStyle.current().accent;paint.style=Paint.Style.STROKE;paint.strokeWidth=dp(2f)
  val sx=gutter+columnX(sheet.selectionLeft)-offsetX;val ex=gutter+columnX(sheet.selectionRight+1)-offsetX;val sy=heading+sheet.selectionTop*rowHeight-offsetY;val ey=heading+(sheet.selectionBottom+1)*rowHeight-offsetY
  canvas.drawRect(sx+dp(1f),sy+dp(1f),ex-dp(1f),ey-dp(1f),paint);canvas.restore()
  paint.style=Paint.Style.FILL;paint.color=UiStyle.current().surface;canvas.drawRect(0f,0f,width.toFloat(),heading,paint);canvas.drawRect(0f,heading,gutter,height.toFloat(),paint)
  paint.typeface=Typeface.DEFAULT_BOLD;paint.textSize=dp(13f);paint.textAlign=Paint.Align.CENTER
  for(c in firstCol..lastCol){val x=gutter+columnX(c)-offsetX;val cellWidth=widthFor(c);canvas.save();canvas.clipRect(gutter,0f,width.toFloat(),heading);paint.color=if(c in sheet.selectionLeft..sheet.selectionRight)UiStyle.current().selection else UiStyle.current().surface;canvas.drawRect(x,0f,x+cellWidth,heading,paint);paint.color=sheet.ink;canvas.drawText(('A'.code+c).toChar().toString(),x+cellWidth/2,heading/2-(paint.ascent()+paint.descent())/2,paint);paint.strokeWidth=dp(.5f);canvas.drawLine(x,0f,x,heading,paint);canvas.restore()}
  for(r in firstRow..lastRow){val y=heading+r*rowHeight-offsetY;canvas.save();canvas.clipRect(0f,heading,gutter,height.toFloat());paint.color=if(r in sheet.selectionTop..sheet.selectionBottom)UiStyle.current().selection else UiStyle.current().surface;canvas.drawRect(0f,y,gutter,y+rowHeight,paint);paint.color=sheet.ink;canvas.drawText((r+1).toString(),gutter/2,y+rowHeight/2-(paint.ascent()+paint.descent())/2,paint);canvas.drawLine(0f,y,gutter,y,paint);canvas.restore()}
  paint.color=UiStyle.current().border;paint.strokeWidth=dp(1f);canvas.drawLine(gutter,0f,gutter,height.toFloat(),paint);canvas.drawLine(0f,heading,width.toFloat(),heading,paint)
  contentDescription=Ui.format("Sheet-raster, %1\$s, %2\$s",sheet.selectionAddress,sheet.display(sheet.key))
 }
}
