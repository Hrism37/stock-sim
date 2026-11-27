package com.stocksim.app.data.provider

/**
 * The first design red line of this project: "no data" and "fetch failed" are
 * different types. The UI renders Failure as "—" and must never turn it into 0.
 */
sealed interface ProviderResult<out T> {

    data class Success<T>(
        val data: T,
        val providerId: String,
        val fetchedAt: Long
    ) : ProviderResult<T>

    /** Cache-only fallback: data is real but older than [ageMillis]. */
    data class Stale<T>(
        val data: T,
        val ageMillis: Long,
        val reason: String
    ) : ProviderResult<T>

    /** The provider answered but has no data for this request. */
    data class Empty(val reason: String) : ProviderResult<Nothing>

    /** The request itself failed (network, decode, upstream error). */
    data class Failure(val reason: String) : ProviderResult<Nothing>
}

fun <T> ProviderResult<T>.dataOrNull(): T? = when (this) {
    is ProviderResult.Success -> data
    is ProviderResult.Stale -> data
    is ProviderResult.Empty -> null
    is ProviderResult.Failure -> null
}

fun ProviderResult<*>.isFailure(): Boolean = this is ProviderResult.Failure

fun ProviderResult<*>.isSuccess(): Boolean = this is ProviderResult.Success

/** Human-readable source line for the "更新于 … · 离线数据" footer. */
fun ProviderResult<*>.sourceLabel(): String = when (this) {
    is ProviderResult.Success -> "更新于 ${formatClock(fetchedAt)}"
    is ProviderResult.Stale -> "更新于 ${formatClock(System.currentTimeMillis() - ageMillis)} · 离线数据"
    is ProviderResult.Empty -> "暂无数据"
    is ProviderResult.Failure -> "行情获取失败"
}

private fun formatClock(epochMillis: Long): String {
    val totalMinutes = (epochMillis / 60_000L) % (24 * 60)
    val hour = (totalMinutes / 60).toInt()
    val minute = (totalMinutes % 60).toInt()
    return "%02d:%02d".format(hour, minute)
}
