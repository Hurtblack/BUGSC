package com.euedrc.bugsc.data

/**
 * 在线查询的稳定状态契约。
 *
 * 旧实现用空列表/null 同时表达“被限流、服务器繁忙、没查到”，调用方无法区分，
 * 也就无法决定该不该提示用户。这里把每种结局显式建模，UI 与仓库据此选择提示文案，
 * 并在所有可恢复失败上回退本地数据。
 */
sealed interface OnlineQueryResult<out T> {
    /** 在线查询成功；[value] 为线上结果。 */
    data class Success<T>(val value: T) : OnlineQueryResult<T>

    /** 在线服务正常应答，但没有匹配记录。不是错误，不提示。 */
    data object NotFound : OnlineQueryResult<Nothing>

    /** 当前公网 IP 的 SCAPI 匿名额度已用尽。 */
    data class RateLimited(
        val retryAfterSeconds: Long? = null,
        val resetAt: Long? = null,
    ) : OnlineQueryResult<Nothing>

    /** 上游明确报服务容量问题。 */
    data class ServerBusy(val retryAfterSeconds: Long? = null) : OnlineQueryResult<Nothing>

    /** 网络超时、解析失败等未分类的不可用。 */
    data object Unavailable : OnlineQueryResult<Nothing>

    /** 当前发行版未包含在线集成；静默使用本地数据，不伪装成服务故障。 */
    data object Disabled : OnlineQueryResult<Nothing>

    val isSuccess: Boolean get() = this is Success

    /** 真正的失败；[NotFound] 是正常应答，不算失败。 */
    val isFailure: Boolean get() = this !is Success && this !is NotFound

    fun valueOrNull(): T? = (this as? Success)?.value
}

/** 保留非成功状态不变，只转换成功值。 */
inline fun <T : Any, R : Any> OnlineQueryResult<T>.map(
    transform: (T) -> R,
): OnlineQueryResult<R> = when (this) {
    is OnlineQueryResult.Success -> OnlineQueryResult.Success(transform(value))
    OnlineQueryResult.NotFound -> OnlineQueryResult.NotFound
    is OnlineQueryResult.RateLimited -> this
    is OnlineQueryResult.ServerBusy -> this
    OnlineQueryResult.Unavailable -> OnlineQueryResult.Unavailable
    OnlineQueryResult.Disabled -> OnlineQueryResult.Disabled
}

/**
 * 需要向用户解释的状态；[NotFound] 与成功不提示。
 *
 * [signedIn] 只影响限流文案：未登录时可以引导去登录换更多额度，已登录时再劝登录就是噪音。
 */
fun OnlineQueryResult<*>.userMessageOrNull(
    signedIn: Boolean = AppServices.auth.isLoggedIn(),
): String? = when (this) {
    is OnlineQueryResult.RateLimited -> OnlineQueryMessages.rateLimited(signedIn)
    is OnlineQueryResult.ServerBusy, OnlineQueryResult.Unavailable -> OnlineQueryMessages.SERVER_BUSY
    is OnlineQueryResult.Success, OnlineQueryResult.NotFound, OnlineQueryResult.Disabled -> null
}

/** 用户可见文案。集中在一处，避免各页面写出不一致的说法。 */
object OnlineQueryMessages {
    /** 匿名额度按公网 IP 共享，登录后额度更高，所以提示登录。 */
    const val RATE_LIMITED_ANONYMOUS = "请登录 SCM 账号获取更多查询额度，或 30 分钟后再试"

    /** 已登录用户的额度也用尽，只能等配额恢复。 */
    const val RATE_LIMITED_SIGNED_IN = "查询额度已用尽，请稍后再试"

    const val SERVER_BUSY = "服务器正忙，请稍后再试"

    fun rateLimited(signedIn: Boolean): String =
        if (signedIn) RATE_LIMITED_SIGNED_IN else RATE_LIMITED_ANONYMOUS
}

/**
 * 一轮用户操作（一次搜索及其详情、组件补全）内只提示一次。
 *
 * 搜索会连带触发多个详情请求，如果每个失败都弹一次 Toast，被限流时用户会连收十几条
 * 相同提示。调用方在每轮开始时 [begin]，之后对每个结果调用 [consume]。
 */
class OnlineQueryStatusReporter(
    private val signedIn: () -> Boolean = { AppServices.auth.isLoggedIn() },
) {
    private var emitted: String? = null

    fun begin() {
        emitted = null
    }

    /** 返回本轮首次出现的提示文案；重复或无需提示时返回 null。 */
    fun consume(result: OnlineQueryResult<*>): String? {
        val message = result.userMessageOrNull(signedIn()) ?: return null
        if (emitted != null) return null
        emitted = message
        return message
    }
}
