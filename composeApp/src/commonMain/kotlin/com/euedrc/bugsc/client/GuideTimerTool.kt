package com.euedrc.bugsc.client

import com.euedrc.bugsc.timer.*
import kotlinx.coroutines.*

/** Reuses the timer page's source/parser/store; no second endpoint or default calibration. */
internal class GuideTimerTool(
    private val store: HangarTimerStore = platformTimerStore(),
    private val sync: suspend () -> HangarTimerSyncCandidate = {
        val script = platformFetchTimerScript()
        withContext(Dispatchers.Default) {
            HangarTimerSync.chooseClosestToNow(currentEpochSeconds(), listOf(HangarTimerSync.candidate(script)))
        }
    },
    private val now: () -> Long = ::currentEpochSeconds,
) {
    suspend fun execute(): GuideToolResult {
        val session = HangarTimerSession(store, now)
        var original: HangarTimerAnchor? = null
        var readable = false
        try {
            session.load()
            currentCoroutineContext().ensureActive()
            original = session.anchor.takeIf { session.confirmed }
            readable = true
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { /* Unknown local data must never be overwritten by an automatic sync. */ }
        try {
            val candidate = withTimeout(30000) { sync() }
            currentCoroutineContext().ensureActive()
            require(candidate.cycleSeconds.isFinite() && candidate.cycleSeconds > 0)
            val fresh = HangarTimerAnchor(candidate.lights.toList(), candidate.projectedAnchorSeconds)
            if (!readable) return render(fresh, "机库同步 ${candidate.name.take(96)}", "已取得上游同步，但本地校准读取失败；未覆盖存档。")
            // The page can have calibrated while the anonymous fetch was suspended.
            val latest = store.load()
            currentCoroutineContext().ensureActive()
            if (latest != original) return if (latest != null) render(latest, "当前本地已确认机库校准", "同步期间发现更新的本地校准，已保留更新；未覆盖。")
                else unavailable("同步期间本地校准已被清除，未覆盖；请进入计时器重新确认。")
            session.applySync(candidate, session.revision)
            currentCoroutineContext().ensureActive()
            return render(session.anchor, "机库同步 ${candidate.name.take(96)}", "已同步并保存上游校准。")
        } catch (timeout: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            return fallback(original, "同步超时")
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { return fallback(original, "同步失败或保存失败") }
    }
    private suspend fun fallback(earlier: HangarTimerAnchor?, reason: String): GuideToolResult {
        currentCoroutineContext().ensureActive()
        val latest = try {
            store.load().also { currentCoroutineContext().ensureActive() }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            return if (earlier == null) unavailable("$reason；最新校准读取失败，也没有此前已确认快照，请进入计时器核对。")
            else render(earlier, "此前已确认机库校准快照", "$reason；最新校准读取失败，无法确认当前校准，以下仅依据此前快照推算。")
        }
        return if (latest == null) unavailable("$reason；当前没有已确认校准，未恢复此前可能已清除的快照，请进入计时器校准/同步。")
        else render(latest, "当前本地已确认机库校准", "$reason，已重新读取当前本地校准；没有写入或覆盖校准。")
    }
    private fun unavailable(text: String) = GuideToolResult(text, "机库校准不可用", false)
    private fun render(anchor: HangarTimerAnchor, source: String, notice: String): GuideToolResult {
        val time = now()
        if (time < anchor.anchorAtSeconds) return unavailable("$notice 系统时钟早于校准，不能确认当前倒计时，请检查时钟或重新校准。")
        val current = HangarTimerEngine.computeStateByElapsed(anchor.lights, time - anchor.anchorAtSeconds)
        val next = HangarTimerEngine.nextOpenAtSeconds(anchor.lights, anchor.anchorAtSeconds, time)
        return GuideToolResult("$notice\n${if (current.phase == HangarTimerEngine.Phase.OPEN) "开启" else "关闭"}；本阶段剩余 ${current.remainingSeconds}秒；下一次开启epoch秒 $next；灯 ${current.lights.joinToString()}；校准epoch秒 ${anchor.anchorAtSeconds}", source)
    }
}
