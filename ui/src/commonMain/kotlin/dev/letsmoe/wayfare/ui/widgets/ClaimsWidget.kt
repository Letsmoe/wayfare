package dev.letsmoe.wayfare.ui.widgets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.session.model.ClaimItem
import dev.letsmoe.wayfare.session.model.ClaimStatus
import dev.letsmoe.wayfare.session.model.Widget
import dev.letsmoe.wayfare.ui.components.Chip
import dev.letsmoe.wayfare.ui.components.PhotoImage
import dev.letsmoe.wayfare.ui.components.PrimaryButton
import dev.letsmoe.wayfare.ui.components.SecondaryButton
import dev.letsmoe.wayfare.ui.components.SurfaceCard
import dev.letsmoe.wayfare.ui.components.TeamLabel
import dev.letsmoe.wayfare.ui.components.photoThumbnail
import dev.letsmoe.wayfare.ui.theme.Danger
import dev.letsmoe.wayfare.ui.theme.Success
import dev.letsmoe.wayfare.ui.theme.TextMuted
import dev.letsmoe.wayfare.ui.theme.Warning
import dev.letsmoe.wayfare.ui.theme.WayfareTheme
import dev.letsmoe.wayfare.ui.theme.teamColor

// The actions of the claims library (`stdlib/claims.lua`), shared by every game that uses it.
private const val ACCEPT = "claim_accept"
private const val DISPUTE = "claim_dispute"
private const val VOTE = "claim_vote"
private const val WITHDRAW = "claim_withdraw"

/** Claims waiting for a judgement: what a team says it did, with the buttons to judge it. */
@Composable
fun ClaimsWidget(
    widget: Widget.Claims,
    context: GameContext,
) {
    val runner = rememberActionRunner(context)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Claims", style = MaterialTheme.typography.titleMedium)
        if (widget.items.isEmpty()) {
            Text("No claims right now.", style = MaterialTheme.typography.bodyMedium, color = WayfareTheme.colors.textMuted)
        }
        widget.items.forEach { claim -> ClaimCard(claim, context, runner) }
    }
    runner.Host()
}

@Composable
private fun ClaimCard(
    claim: ClaimItem,
    context: GameContext,
    runner: ActionRunner,
) {
    val screen = context.screen
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TeamLabel(screen.teamName(claim.team), screen.teamColor(claim.team), Modifier.weight(1f))
            Chip(statusLabel(claim.status), statusColor(claim.status))
        }
        Text("by ${screen.playerName(claim.by)}", style = MaterialTheme.typography.bodySmall, color = WayfareTheme.colors.textMuted)
        Text(claim.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 8.dp))
        val photo = claim.photoEvent?.let { photoThumbnail(context.actions.eventBody(it)) }
        if (photo != null) PhotoImage(photo, Modifier.padding(top = 8.dp), size = 140.dp)
        val open = claim.status == ClaimStatus.Open || claim.status == ClaimStatus.Disputed
        claim.deadline?.takeIf { open }?.let {
            val prefix = if (claim.status == ClaimStatus.Disputed) "Voting ends in" else "Accepted automatically in"
            DeadlineText(prefix, it, Modifier.padding(top = 4.dp))
        }
        ClaimButtons(claim, runner)
    }
}

@Composable
private fun ClaimButtons(
    claim: ClaimItem,
    runner: ActionRunner,
) {
    val canJudge = claim.canAccept || claim.canDispute
    val canAct = claim.canVote || claim.canWithdraw
    if (!canJudge && !canAct) return
    val id = "claim" to claim.id
    FlowRow(
        Modifier.padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (claim.canAccept) {
            PrimaryButton("Accept", onClick = { runner.start(presetAction(ACCEPT, "Accept", id)) }, enabled = !runner.busy)
        }
        if (claim.canDispute) {
            SecondaryButton(
                "Dispute",
                enabled = !runner.busy,
                onClick = { runner.start(presetAction(DISPUTE, "Dispute", id, confirm = "Ask everyone else to vote on this claim?")) },
            )
        }
        if (claim.canVote) {
            PrimaryButton(
                "Vote yes",
                onClick = { runner.start(presetAction(VOTE, "Vote yes", id, "accept" to true)) },
                enabled = !runner.busy,
            )
            SecondaryButton(
                "Vote no",
                onClick = { runner.start(presetAction(VOTE, "Vote no", id, "accept" to false)) },
                enabled = !runner.busy,
            )
        }
        if (claim.canWithdraw) {
            SecondaryButton(
                "Withdraw",
                enabled = !runner.busy,
                onClick = { runner.start(presetAction(WITHDRAW, "Withdraw", id, confirm = "Take this claim back?")) },
            )
        }
    }
}

private fun statusLabel(status: ClaimStatus): String =
    when (status) {
        ClaimStatus.Open -> "Open"
        ClaimStatus.Disputed -> "Disputed"
        ClaimStatus.Accepted -> "Accepted"
        ClaimStatus.Rejected -> "Rejected"
        ClaimStatus.Withdrawn -> "Withdrawn"
    }

private fun statusColor(status: ClaimStatus): Color =
    when (status) {
        ClaimStatus.Open -> Color.White
        ClaimStatus.Disputed -> Warning
        ClaimStatus.Accepted -> Success
        ClaimStatus.Rejected -> Danger
        ClaimStatus.Withdrawn -> TextMuted
    }
