package ai.tambo.foundation.ngoma.services

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toKotlinLocalDateTime

/** Date et heure actuelles, au type attendu par TimeField. */
fun nowLocal(): LocalDateTime = java.time.LocalDateTime.now().toKotlinLocalDateTime()