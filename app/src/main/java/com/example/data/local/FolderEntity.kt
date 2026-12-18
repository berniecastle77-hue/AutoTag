package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey val treeUriString: String,
    val displayName: String,
    val addedAt: Long
)
