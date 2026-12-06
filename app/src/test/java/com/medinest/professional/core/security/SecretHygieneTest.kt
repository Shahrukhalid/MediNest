package com.medinest.professional.core.security

import com.medinest.professional.core.database.entity.AuditChain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SecretHygieneTest {
    @Test fun maskNeverShowsTheWholeKey() {
        assertEquals("sk-or-…7890", Credentials.mask("sk-or-v1-abcdefghijklmnop7890"))
        assertEquals("••••", Credentials.mask("abcd"))
        assertEquals("", Credentials.mask(null))
    }

    @Test fun auditChainCommitsToEveryField() {
        val h = AuditChain.hash("p", "id", "a", "LOGIN", "staff", "e", 1L)
        assertEquals(64, h.length)
        assertNotEquals(h, AuditChain.hash("p", "id", "a", "LOGIN", "staff", "e", 2L))
        assertNotEquals(h, AuditChain.hash("q", "id", "a", "LOGIN", "staff", "e", 1L))
        assertNotEquals(h, AuditChain.hash("p", "id", "b", "LOGIN", "staff", "e", 1L))
    }

    /** Guards against logging that could leak credentials or patient data: the app source must not log at all. */
    @Test fun appSourceDoesNotLogOrPrint() {
        val src = File("src/main/java").takeIf { it.exists() } ?: File("app/src/main/java")
        val offenders = src.walkTopDown().filter { it.extension == "kt" }.flatMap { f ->
            f.readLines().mapIndexedNotNull { i, line ->
                val code = line.substringBefore("//")
                if (Regex("""\bLog\.[vdiwe]\(|\bprintln\(|printStackTrace\(""").containsMatchIn(code)) "${f.name}:${i + 1}" else null
            }
        }.toList()
        assertTrue("logging found: $offenders", offenders.isEmpty())
    }
}
