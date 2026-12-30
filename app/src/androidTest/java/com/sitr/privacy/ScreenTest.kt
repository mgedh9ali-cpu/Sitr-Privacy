package com.sitr.privacy
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
class ScreenTest {
 @get:Rule val ui=createAndroidComposeRule<Main>()
 @Test fun editorNavigation(){
  ui.onNodeWithText(titles()[1]).performScrollTo().performClick()
  ui.onNodeWithText(tr("مقارنة بلا تأثير","Compare original")).assertExists()
 }
}
