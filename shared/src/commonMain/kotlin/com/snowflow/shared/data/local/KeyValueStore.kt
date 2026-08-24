package com.snowflow.shared.data.local

interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
}

