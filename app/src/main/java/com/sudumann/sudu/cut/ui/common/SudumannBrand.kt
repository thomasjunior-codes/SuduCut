package com.sudumann.sudu.cut.ui.common

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sudumann.sudu.cut.R

/** Where SUDUMANN's other apps and games live. */
object SudumannLinks {
    const val WEBSITE = "https://sudumann.github.io/Downloads/"
    const val WEBSITE_DISPLAY = "sudumann.github.io/Downloads"
}

// Width / height of res/drawable/ic_sudumann_wordmark.xml (99 x 12 viewport).
private const val LOGO_ASPECT_RATIO = 99f / 12f

/** The SUDUMANN wordmark, drawn at the given [height]; width follows the logo's proportions. */
@Composable
fun SudumannLogo(
    height: Dp,
    modifier: Modifier = Modifier,
) {
    Image(
        painter = painterResource(R.drawable.ic_sudumann_wordmark),
        contentDescription = stringResource(R.string.brand_name),
        modifier = modifier
            .height(height)
            .aspectRatio(LOGO_ASPECT_RATIO),
    )
}

/** "by [SUDUMANN]" line used under the app title. */
@Composable
fun SudumannByline(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stringResource(R.string.brand_by),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SudumannLogo(height = 9.dp)
    }
}

/** Logo plus the studio's credit line, used at the bottom of the Home screen. */
@Composable
fun SudumannFooter(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 28.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SudumannLogo(height = 14.dp)
        Text(
            text = stringResource(R.string.brand_footer_credit),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
