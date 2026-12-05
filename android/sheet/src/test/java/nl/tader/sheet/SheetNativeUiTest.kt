package nl.tader.sheet
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.*
import android.text.Spanned
import android.text.style.*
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
@Implements(value=Engine::class,isInAndroidSdk=false)
class SheetUiEngineShadow {
 companion object {val calls=mutableListOf<String>();var documents=JSONArray();var failSave=false}
 @Implementation fun call(request:JSONObject,done:(Any?)->Unit,fail:(String)->Unit){
  val op=request.optString("op");calls+=op
  if(op=="save"&&failSave){Handler(Looper.getMainLooper()).post{fail("Synthetic save failure")};return}
  val value:Any=when(op){
   "system_list"->JSONArray().put(JSONObject().put("key","folder:test").put("kind","folder").put("name","User folder").put("parent","")).apply{for(i in 0 until documents.length())put(documents.getJSONObject(i))}
   "office_agenda_sets"->JSONArray()
   "office_calendar_view"->JSONObject().put("documentId",1).put("entries",JSONArray().put(JSONObject().put("id","event").put("title","User event").put("date",java.time.LocalDate.now().toString()).put("time","09:00"))).put("sources",JSONArray()).put("commands",JSONArray())
   "get"->(0 until documents.length()).map{documents.getJSONObject(it).getJSONObject("document")}.firstOrNull{it.getLong("id")==request.getLong("id")}?:JSONObject()
   "save"->JSONObject().put("id",request.optLong("id",1)).put("title",request.optString("title"))
   else->JSONObject()
  }
  Handler(Looper.getMainLooper()).post{done(value)}
 }
}
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27],shadows=[SheetUiEngineShadow::class],instrumentedPackages=["nl.tader.bridge"])
class SheetNativeUiTest {
 private lateinit var activity:EpocActivity
 private lateinit var host:Host
 private class Host(override val activity:EpocActivity):EpocHost {var actions=listOf<EpocCommand>();var opened:EpocApp?=null;override fun commands(items:List<EpocCommand>){actions=items};override fun open(app:EpocApp){opened=app};override fun activate(name:String){};override fun forgetDocument(id:Long){};override fun commandMenu(){}}
 private fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
 private fun idle()=Shadows.shadowOf(Looper.getMainLooper()).idle()
 private fun get(target:Any,name:String):Any?=target.javaClass.getDeclaredField(name).apply{isAccessible=true}.get(target)
 private fun command(id:String)=host.actions.single{it.id==id}
 @Before fun setup(){activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();host=Host(activity);Ui.setLanguage(activity,"nl");UiStyle.set(activity,"light");SheetUiEngineShadow.calls.clear();SheetUiEngineShadow.documents=JSONArray();SheetUiEngineShadow.failSave=false}
 @After fun finish(){PopupRegistry.active().reversed().forEach{it.dismiss()};activity.finish();idle();UiStyle.set(activity,"light")}
 private fun root()=SheetApp(JSONObject().put("id",8).put("title","User sheet").put("body",JSONObject().put("cells",JSONObject().put("A1","Original")).put("formats",JSONObject().put("A1",JSONObject().put("fill",Color.MAGENTA).put("font","monospace").put("size",24).put("border",true))))).create(host)
 @Test fun newOpensBlankAfterSavingAndUntouchedNewDoesNotPersist(){
  activity.setContentView(root());idle();command("sheet.new").action();idle()
  assertTrue(SheetUiEngineShadow.calls.contains("save"));assertNotNull(host.opened)
  assertNull(get(host.opened!!,"doc"))
  host.opened=null
  activity.setContentView(SheetApp().create(host));idle();SheetUiEngineShadow.calls.clear()
  command("sheet.new").action();idle()
  assertFalse(SheetUiEngineShadow.calls.contains("save"));assertNotNull(host.opened)
 }
 @Test fun failedSaveKeepsCurrentEditor(){
  val current=root();activity.setContentView(current);idle();SheetUiEngineShadow.failSave=true
  command("sheet.new").action();idle();assertNull(host.opened);assertTrue(current.isAttachedToWindow)
 }
 @Test fun openFiltersDocumentsAndLoadsSelectedId(){
  activity.setContentView(root());idle()
  val doc=JSONObject().put("id",99).put("kind","sheet").put("title","Chosen").put("body",JSONObject())
  SheetUiEngineShadow.documents=JSONArray().put(JSONObject().put("kind","document").put("name","Chosen").put("parent","folder:test").put("document",doc))
  command("sheet.open").action();idle()
  val chooser=PopupRegistry.active().last() as android.app.AlertDialog
  assertTrue(chooser.listView.adapter.getItem(0).toString().contains("User folder"))
  chooser.listView.performItemClick(null,0,0);idle()
  assertEquals(99L,(get(host.opened!!,"doc") as JSONObject).getLong("id"))
 }
 @Test fun exportCommandsUseSystemSavePicker(){
  root()
  for((commandId,mime,name) in listOf(Triple("sheet.export.xlsx","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet","User sheet.xlsx"),Triple("sheet.export.pdf","application/pdf","User sheet.pdf"))){
   command(commandId).action()
   val intent=Shadows.shadowOf(activity).nextStartedActivity
   assertEquals(android.content.Intent.ACTION_CREATE_DOCUMENT,intent.action)
   assertEquals(mime,intent.type);assertEquals(name,intent.getStringExtra(android.content.Intent.EXTRA_TITLE))
   assertTrue(OfficeFilePicker.result(7194,android.app.Activity.RESULT_CANCELED,null))
  }
 }
 @Test fun xlsxExportIncludesTheCurrentUncommittedCell(){
  val view=root();val input=all(view).filterIsInstance<EditText>().single{it.contentDescription=="Celinhoud"}
  input.setText("Niet eerder opgeslagen")
  val destination=java.io.File(activity.cacheDir,"sheet-export-test.xlsx").apply{delete()}
  command("sheet.export.xlsx").action();Shadows.shadowOf(activity).nextStartedActivity
  OfficeFilePicker.result(7194,android.app.Activity.RESULT_OK,android.content.Intent().setData(android.net.Uri.fromFile(destination)))
  val deadline=System.currentTimeMillis()+5000;var contents=""
  while(contents.isEmpty()&&System.currentTimeMillis()<deadline){Thread.sleep(20);idle();try{java.util.zip.ZipFile(destination).use{zip->contents=zip.getInputStream(zip.getEntry("xl/worksheets/sheet1.xml")).bufferedReader().readText()}}catch(_:Exception){}}
  assertTrue(contents.contains("Niet eerder opgeslagen"))
 }
 @Test fun allCompactFormatControlsAndRightActionsShareMenuObjects(){
  val root=root();val controls=all(root).filter{(it.tag as?EpocCommand)?.id?.startsWith("sheet.format.")==true}
  assertEquals(9,controls.size);controls.forEach{assertSame(command((it.tag as EpocCommand).id),it.tag)}
  assertEquals("Invoegen",command("sheet.sum").group);assertEquals("Opmaak",command("sheet.format.fill").group)
  for(id in listOf("sheet.grid","sheet.go-to","sheet.sum","sheet.formula"))assertSame(command(id),(root as EpocShell).railCommands.single{it.id==id})
  for(id in listOf("sheet.chart","sheet.sort","sheet.print")){assertFalse(command(id).enabled);assertFalse(all(root).any{(it.tag as?EpocCommand)?.id==id})}
 }
 @Test fun formattingSelectorAndMenuReuseHandlersAndCheckedValues(){
  val root=root();val bold=all(root).single{(it.tag as?EpocCommand)?.id=="sheet.format.bold"};bold.performClick();assertTrue(command("sheet.format.bold").checkedNow!!());command("sheet.format.bold").action();assertFalse(command("sheet.format.bold").checkedNow!!())
  command("sheet.format.font").action();val d=PopupRegistry.active().last() as android.app.AlertDialog;d.listView.performItemClick(null,1,1)
  val workspace=all(root).first{it.javaClass.simpleName=="SheetWorkspace"};val formats=get(workspace,"formats") as JSONObject;assertEquals("serif",formats.getJSONObject("A1").getString("font"))
 }
 @Test fun liveThemePreservesPendingInputUserFormatsCellAndGridOffsets(){
  val root=root();activity.setContentView(root);idle();val input=all(root).filterIsInstance<EditText>().single();input.setText("Uncommitted formula");input.setSelection(2,7)
  val workspace=all(root).first{it.javaClass.simpleName=="SheetWorkspace"};val formats=(get(workspace,"formats") as JSONObject).toString();val grid=all(root).single{it.tag=="sheet-grid"};val x=get(grid,"offsetX");val y=get(grid,"offsetY");val before=SheetUiEngineShadow.calls.toList()
  for(style in listOf("light","dark")){UiStyle.set(activity,style);assertEquals("Uncommitted formula",input.text.toString());assertEquals(2,input.selectionStart);assertEquals(7,input.selectionEnd);assertEquals(formats,(get(workspace,"formats") as JSONObject).toString());assertEquals("A1",workspace.javaClass.getDeclaredMethod("getKey").apply{isAccessible=true}.invoke(workspace));assertEquals(x,get(grid,"offsetX"));assertEquals(y,get(grid,"offsetY"));assertEquals(before,SheetUiEngineShadow.calls);assertEquals(UiStyle.current().ink,input.currentTextColor)}
 }
 private fun flush(root:View)=all(root).filterIsInstance<SyncFlushProvider>().single().flushForSync()
 @Test fun untouchedNewWorksheetIsNeverPersisted(){
  val root=SheetApp().create(host);activity.setContentView(root);idle();flush(root);idle();activity.setContentView(View(activity));idle()
  assertFalse(SheetUiEngineShadow.calls.contains("save"))
 }
 @Test fun newWorksheetIsCreatedOnEditOrExplicitSave(){
  val edited=SheetApp().create(host);activity.setContentView(edited);idle();command("sheet.format.bold").action();idle()
  assertTrue(SheetUiEngineShadow.calls.contains("save"));SheetUiEngineShadow.calls.clear();flush(edited);idle()
  assertTrue("a stored worksheet keeps flushing",SheetUiEngineShadow.calls.contains("save"))
  SheetUiEngineShadow.calls.clear()
  val saved=SheetApp().create(host);activity.setContentView(saved);idle();command("sheet.save").action();idle()
  assertTrue(SheetUiEngineShadow.calls.contains("save"))
 }
 @Test fun pendingCellInputOnNewWorksheetIsSavedByFlush(){
  val root=SheetApp().create(host);activity.setContentView(root);idle();val input=all(root).filterIsInstance<EditText>().single();input.requestFocus();input.setText("42");flush(root);idle()
  assertTrue(SheetUiEngineShadow.calls.contains("save"))
 }
 @Test fun openedWorksheetStillFlushes(){
  val root=root();activity.setContentView(root);idle();flush(root);idle()
  assertTrue(SheetUiEngineShadow.calls.contains("save"))
 }
 @Test fun persistenceRule(){
  assertFalse(SheetPersistence.shouldSave(stored=false,user=false))
  assertTrue(SheetPersistence.shouldSave(stored=false,user=true))
  assertTrue(SheetPersistence.shouldSave(stored=true,user=false))
 }
}
