package nl.tader.sheet

import org.junit.Assert.assertEquals
import org.junit.Test

class SheetXlsxTest {
 @Test fun dutchFunctionsBooleansAndSeparatorsBecomeExcelSyntax(){
  assertEquals("IF(TRUE,SUM(A2,1),AVERAGE(2,3))",SheetXlsx.formula("ALS(WAAR;SOM(A2;1);GEMIDDELDE(2;3))"))
  assertEquals("IF(FALSE,\"SOM;WAAR\",COUNT(A1:A2))",SheetXlsx.formula("ALS(ONWAAR;\"SOM;WAAR\";AANTAL(A1:A2))"))
  assertEquals("\"Een \"\"WAAR;SOM\"\" tekst\"&SUM(A1,A2)",SheetXlsx.formula("\"Een \"\"WAAR;SOM\"\" tekst\"&SOM(A1;A2)"))
  assertEquals("_xlfn.IFS(_xlfn.XOR(TRUE,FALSE),_xlfn.CONCAT(\"IFNA\",A1))",SheetXlsx.formula("IFS(XOR(WAAR;ONWAAR);CONCAT(\"IFNA\";A1))"))
 }
}
