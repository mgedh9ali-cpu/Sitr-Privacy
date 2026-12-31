package com.sitr.privacy
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
class ScreenTest {
 @get:Rule val ui=createAndroidComposeRule<Main>()
 @Test fun editorNavigation(){
  ui.onNodeWithText(titles()[1]).performScrollTo().performClick()
  ui.onNodeWithText(tr("مقارنة بلا تأثير","Compare original")).assertExists()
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
 @Test fun selectReadingMode(){
  ui.onNodeWithText(modeLabels()[2]).performScrollTo().performClick()
  ui.runOnIdle { org.junit.Assert.assertEquals(2, config.value.v(key("mode"))) }
 }
}
