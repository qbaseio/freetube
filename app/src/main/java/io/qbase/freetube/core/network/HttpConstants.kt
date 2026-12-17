package io.qbase.freetube.core.network

/**
 * One User-Agent for every request to YouTube (extractor, player, downloader).
 * Stream URLs can be rejected if fetched with a different User-Agent than the one used to resolve them.
 */
const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
