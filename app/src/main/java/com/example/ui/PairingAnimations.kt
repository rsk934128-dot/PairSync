package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.google.firebase.Timestamp
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.max

private const val DEFAULT_SESSION_TTL_SECONDS = 15L * 60L

fun computeRemainingSeconds(expiresAtSeconds: Long?, nowSeconds: Long): Long {
    if (expiresAtSeconds == null) return 0L
    return max(0L, expiresAtSeconds - nowSeconds)
}

fun formatCountdownMmSs(remainingSeconds: Long): String {
    val safe = max(0L, remainingSeconds)
    val mins = safe / 60L
    val secs = safe % 60L
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}

@Composable
fun SessionCountdownBar(
    expiresAt: Timestamp?,
    modifier: Modifier = Modifier
) {
    var remainingSeconds by remember(expiresAt) {
        mutableLongStateOf(
            computeRemainingSeconds(expiresAt?.seconds, System.currentTimeMillis() / 1000L)
        )
    }

    LaunchedEffect(expiresAt) {
        while (true) {
            val nowSec = System.currentTimeMillis() / 1000L
            val next = computeRemainingSeconds(expiresAt?.seconds, nowSec)
            remainingSeconds = next
            if (next <= 0L) break
            delay(1000L)
        }
    }

    val fractionTarget = (remainingSeconds.toFloat() / DEFAULT_SESSION_TTL_SECONDS.toFloat())
        .coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = fractionTarget,
        animationSpec = tween(durationMillis = 450),
        label = "countdown_progress"
    )

    val isExpired = remainingSeconds <= 0L
    val isWarning = remainingSeconds in 1L..120L

    val accentColor = when {
        isExpired -> MaterialTheme.colorScheme.error
        isWarning -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("session_countdown_bar"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Timer,
                    contentDescription = "Session expiry timer",
                    tint = accentColor,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (isExpired) "Code expired" else "Code valid for",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = if (isExpired) "EXPIRED" else formatCountdownMmSs(remainingSeconds),
                style = MaterialTheme.typography.labelMedium,
                color = accentColor,
                modifier = Modifier.testTag("session_countdown_text")
            )
        }

        LinearProgressIndicator(
            progress = { animatedProgress },
            color = accentColor,
            trackColor = accentColor.copy(alpha = 0.18f),
            strokeCap = StrokeCap.Round,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
        )
    }
}

@Composable
fun PairingSuccessDialog(
    visible: Boolean,
    peerName: String,
    syncCode: String,
    onContinueToSync: () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(200)) + scaleIn(
            initialScale = 0.85f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            )
        ),
        exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.9f)
    ) {
        Dialog(onDismissRequest = onContinueToSync) {
            val badgeScale = remember { Animatable(0.4f) }
            LaunchedEffect(Unit) {
                badgeScale.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessLow
                    )
                )
            }

            val infiniteTransition = rememberInfiniteTransition(label = "pulse_ring")
            val ringScale by infiniteTransition.animateFloat(
                initialValue = 0.85f,
                targetValue = 1.45f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1400, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "ring_scale"
            )
            val ringAlpha by infiniteTransition.animateFloat(
                initialValue = 0.45f,
                targetValue = 0f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1400, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "ring_alpha"
            )

            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 8.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.5.dp,
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f),
                        RoundedCornerShape(28.dp)
                    )
                    .testTag("pairing_success_dialog")
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    val pulseColor = MaterialTheme.colorScheme.secondary
                    Box(
                        modifier = Modifier.size(110.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.size(110.dp)) {
                            drawCircle(
                                color = pulseColor.copy(alpha = ringAlpha),
                                radius = (size.minDimension / 2f) * (ringScale / 1.45f)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .scale(badgeScale.value)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.secondaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Verified,
                                contentDescription = "Paired successfully",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(42.dp)
                            )
                        }
                    }

                    Text(
                        text = "Devices Paired!",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Text(
                        text = "$peerName is now linked on Session $syncCode. Requests and approvals sync instantaneously.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(4.dp))

                    Button(
                        onClick = onContinueToSync,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("pairing_success_continue_button")
                    ) {
                        Text("Open Live Sync Channel")
                    }
                }
            }
        }
    }
}
