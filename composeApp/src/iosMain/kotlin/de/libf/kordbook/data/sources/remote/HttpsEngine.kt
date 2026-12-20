package de.libf.kordbook.data.sources.remote

import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.engine.darwin.Darwin

actual val httpsEngine: HttpClientEngineFactory<*> = Darwin
