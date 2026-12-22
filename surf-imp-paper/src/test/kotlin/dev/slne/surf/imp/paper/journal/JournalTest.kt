package dev.slne.surf.imp.paper.journal

import dev.slne.surf.imp.api.result.CreateGiftResult
import dev.slne.surf.imp.api.result.SaveGiftResult
import dev.slne.surf.imp.api.result.WithdrawGiftResult
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Path
import java.util.UUID
import kotlin.io.path.createDirectory
import kotlin.io.path.createFile
import kotlin.io.path.deleteExisting
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.writeText
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull

class JournalTest {

    @TempDir
    lateinit var directory: Path

    private val player = UUID.randomUUID()
    private val stored = byteArrayOf(1)
    private val added = byteArrayOf(2)
    private val removed = byteArrayOf(3)

    private val save = PendingOp.Save(7u, UUID.randomUUID(), "Bob", byteArrayOf(9), 2, false, "", added, removed)
    private val withdraw = PendingOp.Withdraw(7u, UUID.randomUUID(), "Bob", stored, added, "key")

    @Test
    fun `a pending operation survives a restart`() {
        val id = UUID.randomUUID()
        Journal(directory).put(JournalEntry(id, player, op = save))

        val op = assertIs<PendingOp.Save>(Journal(directory).pending().single().op)

        assertEquals(save.lockToken, op.lockToken)
        assertContentEquals(removed, op.removed)
    }

    @Test
    fun `settling turns the operation into a parcel of the same entry`() {
        val journal = Journal(directory)
        val id = UUID.randomUUID()
        journal.put(JournalEntry(id, player, op = withdraw))
        journal.put(JournalEntry(id, player, parcel = listOf(stored)))

        val restarted = Journal(directory)

        assertEquals(emptyList(), restarted.pending())
        assertContentEquals(stored, restarted.parcels(player).single().parcel.single())
        assertEquals(emptyList(), restarted.parcels(UUID.randomUUID()))
    }

    @Test
    fun `removed entries are gone and broken files are kept`() {
        val journal = Journal(directory)
        val id = UUID.randomUUID()
        journal.put(JournalEntry(id, player, parcel = listOf(stored)))
        journal.remove(id)
        directory.resolve("${UUID.randomUUID()}.json").writeText("{")

        val unreadable = mutableListOf<Path>()
        assertNull(Journal(directory) { file, _ -> unreadable.add(file) }[id])
        assertEquals(1, unreadable.size)
        assertEquals(1, directory.listDirectoryEntries().size)
    }

    @Test
    fun `an entry that cannot be replaced or removed stays as it was`() {
        val journal = Journal(directory)
        val id = UUID.randomUUID()
        journal.put(JournalEntry(id, player, parcel = listOf(stored)))

        // Directories in the place of the files make every write and delete fail.
        directory.resolve("$id.tmp").createDirectory()
        assertFailsWith<IOException> { journal.put(JournalEntry(id, player, parcel = listOf(removed))) }
        assertContentEquals(stored, journal.parcels(player).single().parcel.single())
        assertContentEquals(stored, Journal(directory).parcels(player).single().parcel.single())

        directory.resolve("$id.json").deleteExisting()
        directory.resolve("$id.json").createDirectory().resolve("blocker").createFile()
        assertFailsWith<IOException> { journal.remove(id) }
        assertContentEquals(stored, journal.parcels(player).single().parcel.single())
    }

    @Test
    fun `stored items are only released when the microservice let go of them`() {
        assertContentEquals(removed, save.settle(SaveGiftResult.Saved).single())
        assertContentEquals(added, save.settle(SaveGiftResult.LockLost).single())
        assertContentEquals(added, save.settle(SaveGiftResult.Ended).single())

        assertEquals(2, withdraw.settle(WithdrawGiftResult.Withdrawn).size)
        assertContentEquals(added, withdraw.settle(WithdrawGiftResult.LockLost).single())
    }

    @Test
    fun `items of a stored gift do not return`() {
        val send = PendingOp.Send("Alice", UUID.randomUUID(), "Bob", stored, 1, false, "")

        assertEquals(emptyList(), send.settle(CreateGiftResult.Success(1u)))
        assertContentEquals(stored, send.settle(CreateGiftResult.AlreadyGifted).single())
    }
}
