package com.mobilerun.portal.skydive

import org.junit.Assert.*
import org.junit.Test

class RecordingCommandTest {
    @Test fun explicitMultilingualCommands() {
        listOf("Мисс минутка, начни запись экрана!", "сабти экранро фаъол кун", "start screen recording")
            .forEach { assertEquals(RecordingCommand.START, RecordingCommand.parse(it)) }
        listOf("Мисс МИНУТ, выключи запись экрана", "сабтро қатъ кун", "stop screen recording")
            .forEach { assertEquals(RecordingCommand.STOP, RecordingCommand.parse(it)) }
    }
    @Test fun descriptionsAndNegationsDoNotRecord() {
        listOf("не начни запись экрана", "как включить запись экрана", "record screen later",
            "stop screen recording and open call", "режим тикток видео", "запись экрана чист")
            .forEach { assertNull(it, RecordingCommand.parse(it)) }
    }
}
