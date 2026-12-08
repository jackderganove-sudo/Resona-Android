package moe.rukamori.archivetune.resona.stream

import moe.rukamori.archivetune.utils.potoken.BrokenWebViewException
import moe.rukamori.archivetune.utils.potoken.PoTokenException

/**
 * Resona: when may the stream resolver switch to the app's own multi-client resolver
 * (iOS first, clients that return direct URLs without a BotGuard token)?
 *
 * - Before: only without a login and only for some youtubei failures. A failing token
 *   engine (BotGuard redirect loop, "BotGuard HTTP 500", WebView broken, token timeout)
 *   ended in "No stream available" – logged in it hit every song that was not
 *   downloaded, now and then (Pixel, 08.12.2026).
 * - Now: a token-engine failure always tries the other clients (with or without
 *   login); everything else keeps the old rule.
 */
object StreamFallback {
    fun shouldTryNativeClients(
        failure: Throwable,
        hasLogin: Boolean,
        youtubeiWantsAnotherClient: Boolean,
    ): Boolean {
        if (isTokenEngineFailure(failure)) return true
        return !hasLogin && youtubeiWantsAnotherClient
    }

    fun isTokenEngineFailure(failure: Throwable): Boolean =
        causes(failure).any { cause ->
            cause is PoTokenException ||
                cause is BrokenWebViewException ||
                cause is java.net.SocketTimeoutException && cause.message.orEmpty().contains("token", ignoreCase = true)
        }

    private fun causes(failure: Throwable): Sequence<Throwable> =
        generateSequence(failure) { it.cause?.takeIf { next -> next !== it } }.take(16) +
            failure.suppressed.asSequence()
}
