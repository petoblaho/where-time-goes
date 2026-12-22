package sk.usagesync.summary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream

/** A storage app's file that takes only [modes]; "w" leaves the end of a longer old text in place. */
private class FakeFile(var content: ByteArray, private val modes: Set<String>) {
    val tried = mutableListOf<String>()

    fun open(mode: String): OutputStream {
        tried += mode
        if (mode !in modes) throw FileNotFoundException("Unsupported mode: $mode")
        val old = if (mode == "w") content else ByteArray(0)
        return object : ByteArrayOutputStream() {
            override fun close() {
                val new = toByteArray()
                content = new + old.drop(new.size).toByteArray()
            }
        }
    }
}

class OverwriteTest {

    private val old = "a longer old text".toByteArray()

    @Test
    fun `the first mode that empties the file is used`() {
        val file = FakeFile(old, setOf("wt", "rwt", "w"))

        overwrite("new".toByteArray(), old.size, file::open)

        assertEquals("new", String(file.content))
        assertEquals(listOf("wt"), file.tried)
    }

    @Test
    fun `a refused mode falls back to the next`() {
        val file = FakeFile(old, setOf("rwt"))

        overwrite("new".toByteArray(), old.size, file::open)

        assertEquals("new", String(file.content))
        assertEquals(listOf("wt", "rwt"), file.tried)
    }

    @Test
    fun `plain writing leaves nothing of the old text`() {
        val file = FakeFile(old, setOf("w"))

        overwrite("new".toByteArray(), old.size, file::open)

        assertEquals("new", String(file.content).trimEnd())
        assertEquals(old.size, file.content.size)
    }

    @Test
    fun `a file that takes no mode fails, and lost access isn't tried again`() {
        assertThrows(IOException::class.java) { overwrite(old, 0, FakeFile(old, emptySet())::open) }

        var tries = 0
        assertThrows(SecurityException::class.java) {
            overwrite(old, 0) { tries++; throw SecurityException("no access") }
        }
        assertEquals(1, tries)
    }
}
