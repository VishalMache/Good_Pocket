package com.runway.app.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.runway.app.data.AppState
import com.runway.core.Money
import com.runway.core.Weekly
import com.runway.core.WeeklyReview
import java.time.format.DateTimeFormatter

private val dayMonth = DateTimeFormatter.ofPattern("d MMM")

/** One page: where the money went, the small spends, and one thing to try. */
@Composable
fun WeekScreen(state: AppState, onDone: () -> Unit, onBack: () -> Unit) {
    val review = remember(state.txns, state.today) { state.weeklyReview() }

    SubScreen("Your week", onBack) { modifier ->
        Column(modifier.fillMaxSize()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                Muted("${review.from.format(dayMonth)} to ${review.to.format(dayMonth)}")
                WhereItWent(review)
                SmallSpends(review)
                OneThing(review)
            }
            PrimaryButton("Done", Modifier.padding(16.dp), onClick = onDone)
        }
    }
}

@Composable
private fun WhereItWent(review: WeeklyReview) {
    Column {
        Eyebrow("You spent")
        Text(Money.format(review.spent), style = MaterialTheme.typography.displayLarge)
        val diff = review.spent - review.previousSpent
        if (review.previousSpent > 0 && diff != 0L) {
            Muted(
                if (diff > 0) "${Money.format(diff)} more than the week before"
                else "${Money.format(-diff)} less than the week before",
            )
        }
    }
    Section("Where it went") {
        if (review.categories.isEmpty()) Muted("No spends recorded in these seven days.")
        review.categories.take(5).forEach { category ->
            Column(Modifier.padding(vertical = 10.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Text(category.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Text(Money.format(category.amount), style = MaterialTheme.typography.titleSmall)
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
    Section("Small spends") {
        Column {
            if (review.smallCount == 0) {
                Text("No spends under ${Money.format(Weekly.SMALL)} this week.", style = MaterialTheme.typography.bodyLarge)
            } else {
                Text(Money.format(review.smallTotal), style = MaterialTheme.typography.displaySmall)
                Muted("${review.smallCount} ${if (review.smallCount == 1) "spend" else "spends"} under ${Money.format(Weekly.SMALL)}")
                if (review.spent > 0) {
                    Muted("That's ${review.smallTotal * 100 / review.spent}% of everything you spent.", Modifier.padding(top = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun OneThing(review: WeeklyReview) {
    Section("One thing to try") {
        Text(review.tip, style = MaterialTheme.typography.bodyLarge)
        Muted("A new review is ready every seven days.", Modifier.padding(top = 8.dp))
    }
}
