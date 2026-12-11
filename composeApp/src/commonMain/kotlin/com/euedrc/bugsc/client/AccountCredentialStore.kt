package com.euedrc.bugsc.client

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal interface AccountCredentialStore {
    suspend fun read(scope: ServiceScope): String?
    suspend fun save(scope: ServiceScope, value: String)
    suspend fun clear(scope: ServiceScope)
}

internal object PlatformAccountCredentials : AccountCredentialStore {
    override suspend fun read(scope: ServiceScope) = withContext(Dispatchers.Default) {
        when (scope) {
            ServiceScope.RSI -> secureLoadRsiSession()
            ServiceScope.SCM -> secureLoadScmSession()
            else -> error("Invalid account scope")
        }
    }
    override suspend fun save(scope: ServiceScope, value: String) = withContext(Dispatchers.Default) {
        when (scope) {
            ServiceScope.RSI -> secureSaveRsiSession(value)
            ServiceScope.SCM -> secureSaveScmSession(value)
            else -> error("Invalid account scope")
        }
    }
    override suspend fun clear(scope: ServiceScope) = withContext(Dispatchers.Default) {
        when (scope) {
            ServiceScope.RSI -> secureClearRsiSession()
            ServiceScope.SCM -> secureClearScmSession()
            else -> error("Invalid account scope")
        }
    }
}

internal enum class AccountStorageFailure(val message: String) {
    READ("安全存储读取失败，请重试"),
    CORRUPT("保存的登录信息无效，请重新登录"),
    SAVE("会话保存失败，重启后可能需要重新登录"),
    CLEAR("会话清除失败，设备上可能仍保留登录信息"),
    UNAVAILABLE("此平台的安全会话存储不可用"),
}

internal class CredentialStorageUnavailable : Exception()
internal class InvalidAccountCredential : Exception()

// Calls originate on the app dispatcher. Enter the fair mutex before returning to the caller,
// so a new read cannot overtake an already requested logout, even while a save is suspended.
internal class CredentialLane(
    private val scope: CoroutineScope,
    private val mutex: Mutex = Mutex(),
) {
    fun submit(
        current: () -> Boolean,
        failure: AccountStorageFailure,
        report: (AccountStorageFailure?) -> Unit,
        action: suspend () -> Unit,
    ) = scope.launch(start = CoroutineStart.UNDISPATCHED) {
        mutex.withLock {
            if (!current()) return@withLock
            val result = try {
                action()
                null
            } catch (e: CancellationException) {
                throw e
            } catch (_: InvalidAccountCredential) {
                AccountStorageFailure.CORRUPT
            } catch (_: CredentialStorageUnavailable) {
                AccountStorageFailure.UNAVAILABLE
            } catch (_: Exception) {
                failure
            }
            if (current()) report(result)
        }
    }
}
