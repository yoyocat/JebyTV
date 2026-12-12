package com.remby.tv.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccountsTest {

    private fun account(
        id: String,
        server: String = "http://192.168.1.10:8096",
        token: String = "token-$id",
    ) = Account(
        server = server,
        userId = id,
        userName = "user-$id",
        token = token,
        serverKind = "EMBY",
    )

    @Test
    fun roundTripKeepsEveryField() {
        val list = listOf(account("a"), account("b"))
        assertEquals(list, Accounts.decode(Accounts.encode(list)))
    }

    @Test
    fun decodeDropsBrokenLines() {
        val raw = listOf(
            "http://h:8096\tu1\tname\ttok\tEMBY",
            "http://h:8096\tu2",
            "\tu3\tname\ttok\tEMBY",
            "",
            "http://h:8096\tu4\tname\ttok",
        ).joinToString("\n")

        val list = Accounts.decode(raw)
        assertEquals(listOf("u1"), list.map { it.userId })
    }

    @Test
    fun decodeFallsBackToEmbyForUnknownKind() {
        val list = Accounts.decode("http://h:8096\tu1\tname\ttok\t")
        assertEquals("EMBY", list.single().serverKind)
    }

    @Test
    fun decodeNormalizesTrailingSlash() {
        val list = Accounts.decode("http://h:8096/\tu1\tname\ttok\tEMBY")
        assertEquals("http://h:8096", list.single().server)
    }

    @Test
    fun decodeKeepsFirstEntryForDuplicateKey() {
        val list = Accounts.decode(
            "http://h:8096\tu1\tfirst\ttok1\tEMBY\nhttp://h:8096\tu1\tsecond\ttok2\tEMBY",
        )
        assertEquals("first", list.single().userName)
    }

    @Test
    fun upsertReplacesSameAccountAndMovesItFirst() {
        val a = account("a")
        val b = account("b")
        val updated = account("b", token = "fresh")

        val list = Accounts.upsert(Accounts.upsert(emptyList(), a), b)
        val after = Accounts.upsert(list, updated)

        assertEquals(listOf("b", "a"), after.map { it.userId })
        assertEquals("fresh", after.first().token)
    }

    @Test
    fun upsertKeepsSameUserOnAnotherServer() {
        val home = account("u1", server = "http://192.168.1.10:8096")
        val away = account("u1", server = "http://example.com:8096")

        val list = Accounts.upsert(Accounts.upsert(emptyList(), home), away)
        assertEquals(2, list.size)
    }

    @Test
    fun upsertIsCappedAtEight() {
        var list = emptyList<Account>()
        repeat(12) { list = Accounts.upsert(list, account("u$it")) }
        assertEquals(8, list.size)
        assertEquals("u11", list.first().userId)
    }

    @Test
    fun usableDropsAccountsWithoutToken() {
        val list = listOf(account("a"), account("b", token = ""))
        assertEquals(listOf("a"), Accounts.usable(list).map { it.userId })
    }

    @Test
    fun findIgnoresExpiredToken() {
        val list = listOf(account("a"), account("b", token = ""))
        assertNull(Accounts.find(list, account("b").key))
        assertEquals("a", Accounts.find(list, account("a").key)?.userId)
    }

    @Test
    fun removeDropsOnlyTheTarget() {
        val a = account("a")
        val b = account("b")
        val list = Accounts.remove(listOf(a, b), a)
        assertEquals(listOf(b), list)
    }

    @Test
    fun emptyUserNameFallsBackToUserId() {
        val a = Account("http://h:8096", "u1", "", "tok", "EMBY")
        assertEquals("u1", a.displayName)
    }

    @Test
    fun emptyRawDecodesToNothing() {
        assertTrue(Accounts.decode("").isEmpty())
        assertTrue(Accounts.decode("\n\n").isEmpty())
    }
}
