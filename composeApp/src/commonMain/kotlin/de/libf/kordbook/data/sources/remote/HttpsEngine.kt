package de.libf.kordbook.data.sources.remote

import io.ktor.client.engine.HttpClientEngineFactory

/** Client engine for outgoing HTTPS requests; CIO lacks TLS on Kotlin/Native. */
expect val httpsEngine: HttpClientEngineFactory<*>
