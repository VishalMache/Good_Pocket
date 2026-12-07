package com.runway.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.runway.app.data.AppState
import com.runway.core.Money
import com.runway.core.Weekly
import com.runway.core.WeeklyReview
import java.time.format.DateTimeFormatter

private val dayMonth = DateTimeFormatter.ofPattern("d MMM")

/** Three short cards: where the money went, the small spends, and one thing to try. */
@Composable
fun WeekScreen(state: AppState, onDone: () -> Unit, onBack: () -> Unit) {
    val review = remember(state.txns, state.today) { state.weeklyReview() }
    var step by rememberSaveable { mutableIntStateOf(0) }
    BackHandler(enabled = step > 0) { step -= 1 }

    SubScreen("Your week", if (step > 0) ({ step -= 1 }) else onBack) { modifier ->
        Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.align(Alignment.CenterHorizontally)) {
                repeat(3) {
                    Box(
                        Modifier.size(if (it == step) 24.dp else 8.dp, 8.dp).clip(CircleShape).background(
                            if (it <= step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                    )
                }
            }
            AnimatedContent(
                targetState = step,
                transitionSpec = { Motion.step(forward = targetState > initialState) },
                modifier = Modifier.weight(1f),
                label = "week",
            ) { shown ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (shown) {
                        0 -> WhereItWent(review)
                        1 -> SmallSpends(review)
                        else -> OneThing(review)
                    }
                }
            }
            PrimaryButton(if (step < 2) "Next" else "Done") { if (step < 2) step++ else onDone() }
        }
    }
}

@Composable
private fun Card(title: String, content: @Composable () -> Unit) {
    Text(title, style = MaterialTheme.typography.headlineSmall)
    content()
}

@Composable
private fun WhereItWent(review: WeeklyReview) {
    Card("Where it went") {
        Muted("${review.from.format(dayMonth)} to ${review.to.format(dayMonth)}")
        Panel {
            Muted("You spent")
            Text(Money.format(review.spent), style = MaterialTheme.typography.displayMedium)
            val diff = review.spent - review.previousSpent
            if (review.previousSpent > 0 && diff != 0L) {
                Muted(
                    if (diff > 0) "${Money.format(diff)} more than the week before"
                    else "${Money.format(-diff)} less than the week before",
                )
            }
        }
        if (review.categories.isEmpty()) Muted("No spends recorded in these seven days.")
        review.categories.take(5).forEach { category ->
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(category.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text(Money.format(category.amount), style = MaterialTheme.typography.titleMedium)
                }
                Bar(category.amount, review.spent, Modifier.padding(vertical = 6.dp))
                val change = category.amount - category.previous
                Muted(
                    when {
                        category.previous == 0L -> "New this week"
                        change > 0 -> "Up ${Money.format(change)} from last week"
                        change < 0 -> "Down ${Money.format(-change)} from last week"
                        else -> "Same as last week"
                    },
                )
            }
        }
    }
}

@Composable
private fun SmallSpends(review: WeeklyReview) {
    Card("Small spends") {
        Panel {
            if (review.smallCount == 0) {
                Text("No spends under ${Money.format(Weekly.SMALL)} this week.", style = MaterialTheme.typography.titleMedium)
            } else {
                Muted("${review.smallCount} ${if (review.smallCount == 1) "spend" else "spends"} under ${Money.format(Weekly.SMALL)} added up to")
                Text(Money.format(review.smallTotal), style = MaterialTheme.typography.displayMedium)
                if (review.spent > 0) Muted("That's ${review.smallTotal * 100 / review.spent}% of everything you spent.")
            }
        }
        Muted("Small amounts are easy to miss one by one. Added together they show where a week really goes.")
    }
}

@Composable
private fun OneThing(review: WeeklyReview) {
    Card("One thing to try") {
        Panel {
            Text(review.tip, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(vertical = 8.dp))
        }
        Muted("A new review is ready every seven days.")
    }
}
