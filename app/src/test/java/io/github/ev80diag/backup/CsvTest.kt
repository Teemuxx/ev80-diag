package io.github.ev80diag.backup

import java.io.StringReader
import org.junit.Assert.assertEquals
import org.junit.Test

class CsvTest {
    @Test fun plainFields() = assertEquals(listOf("a", "b", "c"), Csv.parseLine("a,b,c"))

    @Test fun emptyFields() = assertEquals(listOf("", "x", ""), Csv.parseLine(",x,"))

    @Test fun quotesAndDoubledQuotes() =
        assertEquals(listOf("3", "CHARGE_AC", "Home, \"wallbox\"", "0.26"), Csv.parseLine("3,CHARGE_AC,\"Home, \"\"wallbox\"\"\",0.26"))

    @Test fun recordsKeepNewlineInsideQuotes() {
        val rows = Csv.records(StringReader("a,\"x\ny\"\nb,c\n")).toList()
        assertEquals(listOf(listOf("a", "x\ny"), listOf("b", "c")), rows)
    }

    @Test fun noTrailingNewline_lastRecordKept() = assertEquals(2, Csv.records(StringReader("a\nb")).count())
}
