package delta2.system.delta2system

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.*

private val accent = Color(0xFF6AEAC0)
private val amber = Color(0xFFFFC064)
private val coral = Color(0xFFFF6658)
private val dim = Color(0xFFB7C9CF)

@Composable
fun MotionOverlay(sample: MotionSample, grid: Boolean) {
    // Cache the exact AB1 integer cell boundaries, including uneven edge cells.
    val cells = remember(sample.width, sample.height, sample.rotation, sample.mirror) {
        fun point(c: Int, r: Int): Offset {
            val (u, v) = mapPoint(boundary(c, sample.width), boundary(r, sample.height),
                sample.rotation, sample.mirror)
            return Offset(u, v)
        }
        Array(CELLS) { i ->
            val a = point(i % SIDE, i / SIDE)
            val b = point(i % SIDE + 1, i / SIDE + 1)
            Rect(min(a.x,b.x), min(a.y,b.y), max(a.x,b.x), max(a.y,b.y))
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val color = if (sample.streak == 2) coral else amber
        val edge = Stroke(0.7.dp.toPx())
        val fine = Stroke(0.35.dp.toPx())
        for (i in cells.indices) {
            val active = sample.active(i)
            if (!active && !grid) continue
            val cell = cells[i]
            val start = Offset(cell.left * size.width, cell.top * size.height)
            val extent = Size(cell.width * size.width, cell.height * size.height)
            if (active) {
                drawRect(color.copy(alpha = .36f), start, extent)
                drawRect(color, start, extent, style = edge)
            } else {
                drawRect(Color.Black.copy(.20f), start, extent, style = edge)
                drawRect(Color.White.copy(.28f), start, extent, style = fine)
            }
        }
    }
}

@Composable
fun MotionPanel(session: PreviewSession) {
    val s = session.sample
    val limit = session.threshold
    val streak = if (s?.threshold == limit) s.streak else 0
    val color = when (streak) { 2 -> coral; 1 -> amber; else -> accent }
    val status = when {
        session.analysisError -> R.string.analysis_error
        s == null -> R.string.starting
        streak == 2 -> R.string.motion
        streak == 1 -> R.string.checking
        else -> R.string.still
    }
    Column(Modifier.fillMaxWidth().background(Color(0xFF192429), RoundedCornerShape(18.dp))
        .padding(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Δ " + (s?.changed ?: "–"), color = Color.White, fontSize = 21.sp,
                fontWeight = FontWeight.Bold)
            Text(" / $CELLS", color = dim, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            Text(stringResource(status), color = color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        val title = stringResource(R.string.threshold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = dim, fontSize = 14.sp)
            val minus = stringResource(R.string.lower)
            val plus = stringResource(R.string.higher)
            IconButton({ session.changeThreshold(limit - 1) }, enabled = limit > 1,
                modifier = Modifier.semantics { contentDescription = minus }) {
                Text("−", fontSize = 22.sp, color = accent)
            }
            Box(Modifier.widthIn(min = 34.dp), contentAlignment = Alignment.Center) {
                Text(limit.toString(), color = Color.White, fontWeight = FontWeight.Bold)
            }
            IconButton({ session.changeThreshold(limit + 1) }, enabled = limit < CELLS,
                modifier = Modifier.semantics { contentDescription = plus }) {
                Text("+", fontSize = 20.sp, color = accent)
            }
            // Squared scale keeps small thresholds easy to select.
            Slider(value = sqrt(limit.toFloat()),
                onValueChange = { session.changeThreshold((it * it).roundToInt()) },
                valueRange = 1f..SIDE.toFloat(),
                modifier = Modifier.weight(1f).semantics {
                    contentDescription = title
                    stateDescription = limit.toString()
                })
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.events, s?.events ?: 0), fontSize = 12.sp, color = dim)
            Text(stringResource(R.string.rate, s?.fps ?: 0f), fontSize = 12.sp, color = dim)
        }
    }
}
