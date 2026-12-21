package com.dparadox.vaultx.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "recycle_bin")
data class TrashItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val originalPath: String, val trashPath: String, val name: String,
    val size: Long, val deletedAt: Long
)

@Entity(tableName = "favorites")
data class Favorite(@PrimaryKey val path: String, val addedAt: Long)

@Entity(tableName = "recents")
data class Recent(@PrimaryKey val path: String, val openedAt: Long)

@Entity(tableName = "share_links")
data class ShareLink(
    @PrimaryKey val id: String, val name: String, val hasPassword: Boolean,
    val expiresAt: Long, val active: Boolean, val createdAt: Long
)

@Entity(tableName = "access_logs")
data class AccessLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val linkId: String, val ip: String, val userAgent: String,
    val event: String, val detail: String, val at: Long
)

@Entity(tableName = "vault_items")
data class VaultItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val originalName: String, val storedName: String, val size: Long, val addedAt: Long
)
