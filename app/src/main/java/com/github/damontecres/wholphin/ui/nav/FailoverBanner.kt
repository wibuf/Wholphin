package com.github.damontecres.wholphin.ui.nav

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.github.damontecres.wholphin.services.failover.FailoverService

/**
 * Fork-only (GooseFlix): a small banner at the top of every page while the app is on the backup
 * server (GooseFlix #1733), so nobody wonders why their libraries look different.
 */
@Composable
fun FailoverBanner(modifier: Modifier = Modifier) {
    val state by FailoverService.state.collectAsState()
    if (!state.onBackup) return
    Box(modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.TopCenter) {
        Text(
            text =
                if (state.mainBack) {
                    "Main server is back. Switching when you finish watching"
                } else {
                    "Backup server: streaming and live TV only"
                },
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            modifier =
                Modifier
                    .background(Color(0xCC8A4B00), RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 4.dp),
        )
    }
}
