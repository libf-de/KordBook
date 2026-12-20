package de.libf.kordbook.data.sources.remote

import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.engine.cio.CIO

actual val httpsEngine: HttpClientEngineFactory<*> = CIO
