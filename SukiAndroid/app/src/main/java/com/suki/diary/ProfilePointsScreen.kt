package com.suki.diary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect

internal data class PointsEntry(val id: String, val kind: String, val delta: Long, val reason: String, val createdAt: Instant)
internal data class PointsPage(val balance: Long, val items: List<PointsEntry>, val nextBefore: String?)

private val PointsTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
private const val PointsPrefetchRows = 6

@Composable
internal fun ProfilePointsScreen(
    fallbackBalance: Long?, zone: ZoneId, back: () -> Unit, load: suspend (String?) -> PointsPage,
    initialPage: PointsPage? = null,
) {
    val latestLoad by rememberUpdatedState(load)
    val listState = rememberLazyListState()
    var balance by remember { mutableStateOf(initialPage?.balance) }
    val entries = remember { mutableStateListOf<PointsEntry>().apply { addAll(initialPage?.items.orEmpty()) } }
    var before by remember { mutableStateOf<String?>(null) }
    var nextBefore by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(initialPage == null) }
    var failure by remember { mutableStateOf(false) }

    fun loadPage(cursor: String?) {
        if (loading) return
        before = cursor
        failure = false
        loading = true
        attempt++
    }

    LaunchedEffect(attempt) {
        if (initialPage != null && attempt == 0) return@LaunchedEffect
        val requestedBefore = before
        try {
            val page = latestLoad(requestedBefore)
            balance = page.balance
            if (requestedBefore == null) entries.clear()
            entries.addAll(page.items)
            nextBefore = page.nextBefore
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failure = true
        } finally {
            loading = false
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            nextBefore.takeIf { !loading && !failure && lastVisible >= entries.size - PointsPrefetchRows }
        }.collect { cursor ->
            if (cursor != null && cursor == nextBefore && !failure) loadPage(cursor)
        }
    }

    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        SukiPageHeader("积分明细", back)
        LazyColumn(
            Modifier.widthIn(max = 480.dp).fillMaxWidth().weight(1f),
            state = listState,
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            item {
                ProfilePointsSummary(balance ?: fallbackBalance)
            }
            items(entries, key = { it.id }) { entry ->
                val label = when (entry.kind) {
                    "CHECK_IN" -> "发布打卡"
                    "CHECK_IN_REMOVED" -> "删除打卡"
                    "ADMIN_GRANT" -> "后台发放"
                    else -> "积分变动"
                }
                val recordedTime = remember(entry.createdAt, zone) { PointsTime.format(entry.createdAt.atZone(zone)) }
                Row(Modifier.fillMaxWidth().logPanel(16.dp, 0.dp).padding(13.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(label, color = LogInk, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(entry.reason, color = LogControlInk, fontSize = 13.sp)
                        Text(recordedTime, color = LogMuted, fontSize = 12.sp)
                    }
                    val positive = entry.delta > 0
                    Text(if (positive) "+${entry.delta}" else entry.delta.toString(),
                        color = if (positive) Color(0xFF287347) else Color(0xFFAC4E38),
                        fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                }
            }
            if (loading || failure || entries.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                        when {
                            loading -> CircularProgressIndicator(Modifier.size(23.dp), color = LogOrange, strokeWidth = 2.dp)
                            failure -> Primary("加载失败，重试", { loadPage(before) }, quiet = true)
                            else -> Text("暂无积分记录", color = LogMuted, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}
