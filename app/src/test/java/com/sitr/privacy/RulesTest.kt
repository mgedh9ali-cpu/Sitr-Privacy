package com.sitr.privacy

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime

class RulesTest {
 private val monday=LocalDateTime.of(2026,12,28,0,0)
 private val c=mapOf("schedule" to 1,"days" to 1)
 @Test fun boundaries(){
  assertFalse(c.scheduled(monday.plusMinutes(539)))
  assertTrue(c.scheduled(monday.plusHours(9)))
  assertFalse(c.scheduled(monday.plusHours(17)))
  assertFalse(c.scheduled(monday.plusHours(33)))
 }
 @Test fun overnight(){
  val night=c+mapOf("start" to 1320,"end" to 120)
  assertFalse(night.scheduled(monday.plusHours(1)))
  assertTrue(night.scheduled(monday.plusHours(25)))
  assertFalse(night.scheduled(monday.plusHours(26)))
 }
 @Test fun opacity(){
  assertEquals(.76f,strength(120,1f),.001f)
  assertEquals(.25f,strength(50,.5f),.001f)
  assertEquals(0f,strength(-1,.8f),.001f)
 }
 @Test fun independent(){
  val settings=mapOf("h.level" to 85,"level" to 15)
  assertEquals(85,settings.visualAt(true).v("level"))
  assertEquals(15,settings.visualAt(false).v("level"))
 }
 @Test fun backup(){
  assertEquals(mapOf("level" to 70),mapOf("lock" to 1,"panic" to 1,"auto" to 1,"level" to 70).exported())
  assertNull(range("pkg:invalid/key"))
  assertFalse(0 in range("width")!!)
 }
}
