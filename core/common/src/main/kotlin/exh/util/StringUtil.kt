package exh.util

fun Collection<String>.dropBlank() = filter { it.isNotBlank() }

fun String.trimOrNull() = trim().nullIfBlank()

fun String.nullIfBlank(): String? = ifBlank { null }
