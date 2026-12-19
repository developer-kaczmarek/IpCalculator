package io.github.kaczmarek.ipcalculator.root.root

import androidx.lifecycle.ViewModel
import io.github.kaczmarek.ipcalculator.core.data.AppThemeRepository
import io.github.kaczmarek.ipcalculator.core.model.ThemeType
import kotlinx.coroutines.flow.StateFlow

class RootViewModel(
    themeRepository: AppThemeRepository,
) : ViewModel() {

    val themeType: StateFlow<ThemeType> = themeRepository.observeThemeType()
}