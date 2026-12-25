package pt.ismai.farol.ui.screens.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import pt.ismai.farol.R
import pt.ismai.farol.domain.LookalikeKind
import pt.ismai.farol.domain.LookalikeWarning

/** Why the name of a site may be imitating another one. */
@Composable
internal fun lookalikeReason(warning: LookalikeWarning): String = when (warning.kind) {
    LookalikeKind.MIXED_ALPHABETS -> stringResource(R.string.lookalike_mixed, warning.shown)
    LookalikeKind.OTHER_ALPHABET -> stringResource(R.string.lookalike_other, warning.shown)
    LookalikeKind.SIMILAR_TO_BRAND -> stringResource(R.string.lookalike_brand, warning.brand.orEmpty())
}
