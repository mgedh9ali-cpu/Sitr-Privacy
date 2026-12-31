package com.sitr.privacy
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
class ScreenTest {
 @get:Rule val ui=createAndroidComposeRule<Main>()
 @Test fun oneTileAndMinimalHome(){
  org.junit.Assert.assertEquals(1, tiles.size)
  ui.onNodeWithText(screenTitle()).assertExists()
  ui.onNodeWithText(notificationTitle()).assertExists()
  ui.onNodeWithText(addTileTitle()).assertExists()
  ui.onNodeWithText(simpleSettingsTitle()).assertExists()
  ui.onNodeWithText(advancedTitle()).assertDoesNotExist()
  ui.onNodeWithText(modeLabels()[1]).assertDoesNotExist()
  ui.onAllNodes(hasClickAction()).assertCountEquals(4)
 }
 @Test fun normalCoversAllCorners(){
  ui.runOnIdle {
   val v = Filter(ui.activity)
   for ((w,h) in listOf(360 to 800,800 to 360)) {
    v.layout(0,0,w,h)
    val image = android.graphics.Bitmap.createBitmap(w,h,android.graphics.Bitmap.Config.ARGB_8888)
    v.style = mapOf("mode" to 0, "color" to 0)
    v.draw(android.graphics.Canvas(image))
    for (x in listOf(0,w/2,w-1)) for (y in listOf(0,h/2,h-1)) {
     org.junit.Assert.assertEquals(android.graphics.Color.BLACK,image.getPixel(x,y))
    }
    image.recycle()
   }
  }
 }
 @Test fun dashboardHasActivationButton(){
  ui.onNodeWithText(tr("تفعيل الحماية", "Turn on")).assertExists()
 }
 @Test fun sidePixels(){
  ui.runOnIdle {
   val view = Filter(ui.activity)
   view.layout(0,0,1000,600)
   val bitmap = android.graphics.Bitmap.createBitmap(1000,600,android.graphics.Bitmap.Config.ARGB_8888)
   view.style = focusPreset(1,false)
   view.draw(android.graphics.Canvas(bitmap))
   for (x in 351..648) org.junit.Assert.assertEquals(0, bitmap.getPixel(x,300))
   for (x in listOf(10,990)) org.junit.Assert.assertEquals(255, android.graphics.Color.alpha(bitmap.getPixel(x,300)))
   bitmap.recycle()
  }
 }
 @Test fun serviceStartsAndStops(){
  org.junit.Assume.assumeTrue(allowed())
  val old = config.value
  try {
   ui.runOnIdle { change(simpleScreenConfig(100) + ("seal" to 0)); runCommand("start") }
   ui.waitUntil(6000) { status.value == 100 }
   ui.runOnIdle { runCommand("stop") }
   ui.waitUntil(6000) { status.value == -1 && Shade.instance == null }
  } finally {
   ui.runOnIdle { runCommand("stop"); change(old,config.value.keys) }
  }
 }
 @Test fun solidCoverPausesInsideSitr(){
  org.junit.Assume.assumeTrue(allowed())
  val old = config.value
  try {
   ui.runOnIdle { change(simpleScreenConfig(70) + ("seal" to 1)); runCommand("start") }
   ui.waitUntil(6000) { settingsOpen && Shade.instance != null && status.value == 0 }
   ui.runOnIdle { runCommand("stop") }
   ui.waitUntil(6000) { Shade.instance == null && status.value == -1 }
  } finally {
   ui.runOnIdle { runCommand("stop"); change(old,config.value.keys) }
  }
 }
 @Test fun notificationsGoToSimpleSystemHelp(){
  ui.onNodeWithText(notificationTitle()).performScrollTo().performClick()
  ui.onNodeWithText(tr("فتح إعدادات الهاتف","Open phone settings")).assertExists()
  ui.onNodeWithText(tr("منح الوصول أو سحبه", "Grant or revoke access")).assertDoesNotExist()
 }
 @Test fun importRejectsPrivilegeChangesAndNumericStrings(){
  for (json in listOf(
   """{"version":1,"lock":0}""",
   """{"version":1,"manual":1}""",
   """{"version":1,"level":"70"}""",
   """{"version":"1","level":70}""",
   """{"version":1,"level":101}"""
  )) org.junit.Assert.assertTrue(runCatching { parse(json,true) }.isFailure)
  val safe = mapOf("level" to 70, "h.mode" to 2, "language" to 1)
  org.junit.Assert.assertEquals(safe,parse(safe.json(),true))
 }
 @Test fun settingsHasOneStrengthControl(){
  ui.onNodeWithText(simpleSettingsTitle()).performScrollTo().performClick()
  ui.onNodeWithText(tr("قوة التعتيم", "Dimming strength"), substring=true).assertExists()
  ui.onNodeWithText(modeLabels()[2]).assertDoesNotExist()
 }
}
