package com.example.nanadrop.data.storage

import android.content.ContentResolver
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class ExportedListing(
    val id: Int,
    val title: String,
    val category: String,
    val platform: String,
    val price: Double,
    val sellerName: String,
    val description: String,
    val isSold: Boolean
)

class ListingsFileStorage(
    private val contentResolver: ContentResolver
) {

    suspend fun writeListingsJson(uri: Uri, items: List<ExportedListing>): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val jsonArray = JSONArray()
                items.forEach { item ->
                    val obj = JSONObject().apply {
                        put("id", item.id)
                        put("title", item.title)
                        put("category", item.category)
                        put("platform", item.platform)
                        put("price", item.price)
                        put("sellerName", item.sellerName)
                        put("description", item.description)
                        put("isSold", item.isSold)
                    }
                    jsonArray.put(obj)
                }

                val payload = jsonArray.toString(2)
                contentResolver.openOutputStream(uri)?.use { outputStream ->
                    outputStream.write(payload.toByteArray(Charsets.UTF_8))
                    outputStream.flush()
                } ?: error("Failed to open output stream")

                items.size
            }
        }

    suspend fun readListingsJson(uri: Uri): Result<List<ExportedListing>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val rawText = contentResolver.openInputStream(uri)?.use { inputStream ->
                    inputStream.bufferedReader(Charsets.UTF_8).readText()
                } ?: error("Failed to open input stream")

                val jsonArray = JSONArray(rawText)
                val result = mutableListOf<ExportedListing>()

                for (i in 0 until jsonArray.length()) {
                    val obj = jsonArray.optJSONObject(i) ?: continue
                    val title = obj.optString("title", "").trim()
                    if (title.isEmpty()) continue

                    result.add(
                        ExportedListing(
                            id = obj.optInt("id", 0),
                            title = title,
                            category = obj.optString("category", "General"),
                            platform = obj.optString("platform", "PC"),
                            price = obj.optDouble("price", 0.0),
                            sellerName = obj.optString("sellerName", "Seller"),
                            description = obj.optString("description", ""),
                            isSold = obj.optBoolean("isSold", false)
                        )
                    )
                }

                result
            }
        }
}