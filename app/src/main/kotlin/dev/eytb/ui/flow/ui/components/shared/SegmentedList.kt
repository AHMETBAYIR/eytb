/*
 * Kaynak: Flow (GPL-3.0), ui/components/shared/SegmentedList.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Shape

/**
 * Shape of row [index] in a segmented list of [count] rows: the outer rows carry the group's
 * rounded ends, the middle rows the small corners. The playing row keeps the group shape and is
 * told apart by its artwork colours instead.
 */
@Composable
fun flowSegmentShape(
    index: Int,
    count: Int,
): Shape = flowSegmentShapes(index = index, count = count)
