package com.rxdev.automate.core

/**
 * Lightweight descriptor for each automation shown on the Automations tab.
 * Adding a new automation later is as simple as adding a route and a card descriptor.
 */
data class AutomationItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val statusLabel: String,
    val isActive: Boolean,
    val detailHint: String? = null,
)
