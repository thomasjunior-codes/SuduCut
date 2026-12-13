package com.sudumann.sudu.cut.data.local

import kotlinx.serialization.json.Json

/** The one Json configuration used to read and write project JSON stored in Room. */
object ProjectJson {
    val instance: Json = Json {
        // Old drafts keep loading after fields are added or removed in later app versions.
        ignoreUnknownKeys = true
        // Missing or unrecognised enum values fall back to the property's default.
        coerceInputValues = true
        // Store defaults explicitly so a saved draft is self-describing.
        encodeDefaults = true
        explicitNulls = false
    }
}
