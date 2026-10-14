package atrium.features.skills

import atrium.core.server.AccessControl
import atrium.core.server.AccessGrant
import atrium.core.server.AccessLevel
import atrium.core.server.ApiProblem
import atrium.core.server.EveryoneAccess
import atrium.core.server.MyAccess
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Reads back what [ZipWriter] wrote: the end record, the central directory and each local entry. */
private class ZipReader(
    val bytes: ByteArray,
) {
    fun u16(at: Int): Int = (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8)

    fun u32(at: Int): Long = (u16(at).toLong()) or (u16(at + 2).toLong() shl 16)

    data class Entry(
        val name: String,
        val flags: Int,
        val method: Int,
        val crc: Long,
        val compressed: Long,
        val size: Long,
        val data: ByteArray,
    )

    fun entries(): List<Entry> {
        val end = bytes.size - 22
        check(u32(end) == 0x06054b50L) { "no end record" }
        val count = u16(end + 10)
        check(u16(end + 8) == count)
        val cdSize = u32(end + 12).toInt()
        var p = u32(end + 16).toInt()
        check(p + cdSize == end) { "central directory size" }
        return (0 until count).map {
            check(u32(p) == 0x02014b50L) { "central header $it" }
            val nameLen = u16(p + 28)
            val name = bytes.copyOfRange(p + 46, p + 46 + nameLen).decodeToString()
            val local = u32(p + 42).toInt()
            check(u32(local) == 0x04034b50L) { "local header $it" }
            check(u16(local + 26) == nameLen)
            check(bytes.copyOfRange(local + 30, local + 30 + nameLen).decodeToString() == name)
            val size = u32(local + 22)
            check(u32(p + 16) == u32(local + 14)) { "crc in both headers" }
            val start = local + 30 + nameLen + u16(local + 28)
            val e = Entry(name, u16(p + 8), u16(p + 10), u32(p + 16), u32(p + 20), u32(p + 24), bytes.copyOfRange(start, start + size.toInt()))
            p += 46 + nameLen + u16(p + 30) + u16(p + 32)
            e
        }
    }
}

class ZipWriterTest {
    @Test
    fun crc32CheckValues() {
        assertEquals(0xCBF43926L, Crc32.of("123456789".encodeToByteArray()))
        assertEquals(0L, Crc32.of(ByteArray(0)))
        assertEquals(0x414FA339L, Crc32.of("The quick brown fox jumps over the lazy dog".encodeToByteArray()))
        // bytes above 0x7F (negative in Kotlin) are handled as unsigned
        assertEquals(0xFFFFFFFFL, Crc32.of(byteArrayOf(-1, -1, -1, -1)))
    }

    @Test
    fun storedEntriesReadBack() {
        val skill = "---\nname: my-skill\ndescription: Test\n---\n# Héllo ✓\n".encodeToByteArray()
        val binary = ByteArray(300) { (it * 7).toByte() }
        val zip =
            ZipWriter.write(
                listOf(
                    ZipEntry("my-skill/SKILL.md", skill),
                    ZipEntry("my-skill/ref/a.txt", "alpha".encodeToByteArray()),
                    ZipEntry("my-skill/bin/data.bin", binary),
                    ZipEntry("my-skill/empty.txt", ByteArray(0)),
                ),
            )
        assertEquals(0x50, zip[0].toInt())
        assertEquals(0x4B, zip[1].toInt())
        val entries = ZipReader(zip).entries()
        assertEquals(listOf("my-skill/SKILL.md", "my-skill/ref/a.txt", "my-skill/bin/data.bin", "my-skill/empty.txt"), entries.map { it.name })
        for ((e, data) in entries.zip(listOf(skill, "alpha".encodeToByteArray(), binary, ByteArray(0)))) {
            assertEquals(0, e.method, "stored")
            assertEquals(0x0800, e.flags, "UTF-8 names")
            assertEquals(data.size.toLong(), e.size)
            assertEquals(e.size, e.compressed)
            assertEquals(Crc32.of(data), e.crc)
            assertTrue(e.data.contentEquals(data))
        }
    }

    @Test
    fun utf8NamesAndAnEmptyArchive() {
        val entries = ZipReader(ZipWriter.write(listOf(ZipEntry("skill/notes-ü.md", "x".encodeToByteArray())))).entries()
        assertEquals("skill/notes-ü.md", entries.single().name)
        val empty = ZipWriter.write(emptyList())
        assertEquals(22, empty.size)
        assertTrue(ZipReader(empty).entries().isEmpty())
    }
}

class SkillsFormTest {
    @Test
    fun slugPattern() {
        // SKILL-4
        for (bad in listOf("Release-notes", "-x", "x-", "a--b", "a".repeat(65), "a_b", "", "a b", "é")) {
            assertTrue(SkillsLogic.slugError(bad) != null, "refuses '$bad'")
        }
        for (good in listOf("release-notes2", "a", "a1", "x-y-z", "a".repeat(64), "9lives")) {
            assertNull(SkillsLogic.slugError(good), "accepts '$good'")
        }
        assertEquals("Use lowercase letters only.", SkillsLogic.slugError("Release-notes"))
    }

    @Test
    fun slugFromName() {
        assertEquals("release-notes", SkillsLogic.slugFrom("Release notes"))
        assertEquals("q3-report-v2", SkillsLogic.slugFrom("  Q3 report — v2! "))
        assertEquals("", SkillsLogic.slugFrom("!!!"))
        // cut to 64 characters, then a trailing hyphen is dropped
        val long = SkillsLogic.slugFrom("a ".repeat(80))
        assertTrue(long.length in 63..64, long)
        assertNull(SkillsLogic.slugError(long))
        assertNull(SkillsLogic.slugError(SkillsLogic.slugFrom("word ".repeat(30))))
        assertEquals("Release notes", SkillsLogic.nameFromSlug("release-notes"))
    }

    @Test
    fun formValidation() {
        val ok = SkillForm(name = "Release notes", slug = "release-notes", description = "Use for changelogs", instructions = "# Steps")
        assertTrue(SkillsLogic.validate(ok, creating = true).isEmpty())
        val empty = SkillsLogic.validate(SkillForm(instructions = "   \n "), creating = true)
        assertEquals(setOf("name", "slug", "description", "instructions"), empty.keys)
        // the slug is not checked when editing (it can't change)
        assertEquals(setOf("name", "description", "instructions"), SkillsLogic.validate(SkillForm(instructions = " "), creating = false).keys)
        // SKILL-5: a 1025-character description
        assertTrue(SkillsLogic.validate(ok.copy(description = "d".repeat(1025)), creating = false).containsKey("description"))
        assertTrue(SkillsLogic.validate(ok.copy(name = "n".repeat(201)), creating = false).containsKey("name"))
        // 200 KB counted in UTF-8 bytes
        assertTrue(SkillsLogic.validate(ok.copy(instructions = "a".repeat(204_800)), creating = false).isEmpty())
        assertTrue(SkillsLogic.validate(ok.copy(instructions = "é".repeat(102_401)), creating = false).containsKey("instructions"))
    }

    @Test
    fun tags() {
        assertEquals(listOf("writing", "release"), SkillsLogic.parseTags(" writing, release ,, Writing ,"))
        assertEquals(emptyList(), SkillsLogic.parseTags(" , "))
    }

    @Test
    fun filePaths() {
        // SKILL-9
        for (bad in listOf("../x", "/x", "a/./b", "SKILL.md", "skill.md", "a/b/c/d/e/f/g/h/i", "a\\b", "a b.md", "", "a//b")) {
            assertTrue(SkillsLogic.filePathError(bad) != null, "refuses '$bad'")
        }
        for (good in listOf("templates/report.md", "scripts/fill_form.py", "docs/SKILL.md", "a/b/c/d/e/f/g/h", ".env.example")) {
            assertNull(SkillsLogic.filePathError(good), "accepts '$good'")
        }
    }

    @Test
    fun pickedFolders() {
        assertTrue(SkillsLogic.ignoredInFolder("my-skill/.DS_Store"))
        assertTrue(SkillsLogic.ignoredInFolder("my-skill/__MACOSX/x"))
        assertTrue(SkillsLogic.ignoredInFolder("my-skill/.git/config"))
        assertFalse(SkillsLogic.ignoredInFolder("my-skill/ref/a.txt"))
        assertTrue(SkillsLogic.folderHasSkillFile(listOf("my-skill/SKILL.md", "my-skill/ref/a.txt")))
        assertFalse(SkillsLogic.folderHasSkillFile(listOf("my-skill/inner/SKILL.md")))
        assertEquals("my-skill.zip", SkillsLogic.zipNameFor(listOf("my-skill/SKILL.md")))
    }

    @Test
    fun problems() {
        assertEquals(
            "SKILL.md: name must be lowercase",
            SkillsLogic.importErrorText(ApiProblem(422, "skills.zip_invalid", "The zip file is not a skill", "SKILL.md: name must be lowercase")),
        )
        assertTrue(SkillsLogic.importErrorText(ApiProblem(409, "skills.slug_taken", "t", "d")).startsWith("Another skill already uses this id"))
        assertTrue(SkillsLogic.importErrorText(ApiProblem(413, "payload_too_large", "t")).contains("25 MB"))
        assertTrue(SkillsLogic.saveErrorText(ApiProblem(412, "version_mismatch", "t")).contains("Someone else changed"))
    }

    @Test
    fun accessAndRights() {
        assertEquals("Private", SkillsLogic.accessSummary(null))
        assertEquals("Private", SkillsLogic.accessSummary(AccessControl(EveryoneAccess.None, emptyList())))
        val grant = AccessGrant("group", "g1", AccessLevel.Read)
        assertEquals("Shared with 1", SkillsLogic.accessSummary(AccessControl(EveryoneAccess.None, listOf(grant))))
        assertEquals("Everyone can use · shared with 1", SkillsLogic.accessSummary(AccessControl(EveryoneAccess.Read, listOf(grant))))
        assertTrue(SkillsLogic.canWrite(MyAccess.Write))
        assertFalse(SkillsLogic.canWrite(MyAccess.Read))
        assertFalse(SkillsLogic.isOwner(MyAccess.Write))
        assertEquals(listOf(EveryoneAccess.None), SkillsLogic.everyoneOptions(canPublic = false, current = EveryoneAccess.None))
        assertEquals(listOf(EveryoneAccess.None, EveryoneAccess.Read), SkillsLogic.everyoneOptions(false, EveryoneAccess.Read))
        assertEquals(3, SkillsLogic.everyoneOptions(true, EveryoneAccess.None).size)
    }
}
