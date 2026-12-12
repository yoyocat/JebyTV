package com.remby.tv.data

data class Account(
    val server: String,
    val userId: String,
    val userName: String,
    val token: String,
    val serverKind: String,
) {
    val key: String get() = Accounts.key(this)

    val displayName: String get() = userName.ifEmpty { userId }
}

internal object Accounts {

    private const val SEP = '\t'

    private const val FIELD_COUNT = 5

    fun key(a: Account): String = a.server + "|" + a.userId

    fun decode(raw: String): List<Account> =
        raw.lineSequence()
            .mapNotNull { line ->
                val p = line.split(SEP)
                if (p.size < FIELD_COUNT) return@mapNotNull null
                val server = p[0].trim().trimEnd('/')
                val uid = p[1]
                if (server.isEmpty() || uid.isEmpty()) return@mapNotNull null
                Account(
                    server = server,
                    userId = uid,
                    userName = p[2],
                    token = p[3],
                    serverKind = p[4].ifEmpty { "EMBY" },
                )
            }
            .distinctBy { key(it) }
            .toList()

    fun encode(list: List<Account>): String =
        list.joinToString("\n") {
            "${it.server}$SEP${it.userId}$SEP${it.userName}$SEP${it.token}$SEP${it.serverKind}"
        }

    fun upsert(list: List<Account>, account: Account): List<Account> =
        (listOf(account) + list.filterNot { key(it) == key(account) }).take(MAX)

    fun remove(list: List<Account>, target: Account): List<Account> =
        list.filterNot { key(it) == key(target) }

    fun usable(list: List<Account>): List<Account> = list.filter { it.token.isNotEmpty() }

    fun find(list: List<Account>, wanted: String): Account? =
        list.firstOrNull { key(it) == wanted && it.token.isNotEmpty() }

    private const val MAX = 8
}
