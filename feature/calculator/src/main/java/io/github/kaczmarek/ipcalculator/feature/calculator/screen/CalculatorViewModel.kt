package io.github.kaczmarek.ipcalculator.feature.calculator.screen

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.kaczmarek.ipcalculator.core.data.CalculatorRepository
import io.github.kaczmarek.ipcalculator.core.ui.R
import io.github.kaczmarek.ipcalculator.core.ui.model.UiText
import io.github.kaczmarek.ipcalculator.core.ui.utils.empty
import io.github.kaczmarek.ipcalculator.feature.calculator.model.CIDRUiModel
import io.github.kaczmarek.ipcalculator.feature.calculator.model.OctetUiModel
import io.github.kaczmarek.ipcalculator.feature.calculator.model.asUiModel
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val DOT_SYMBOL = '.'
private const val ZERO_SYMBOL = '0'
private const val CIDR_DELIMITER = '/'
private const val FIRST_OCTET_PLACEHOLDER = "192"
private const val SECOND_OCTET_PLACEHOLDER = "168"
private const val THIRD_AND_FOURTH_OCTETS_PLACEHOLDER = "1"
private const val CIDR_PREFIX_PLACEHOLDER = "24"
private const val OCTET_COUNT = 4
private const val MAX_OCTET_LENGTH = 3
private const val MAX_OCTET_VALUE = 0xFF
private const val MAX_CIDR_VALUE = 32

internal class CalculatorViewModel(
    private val calculatorRepository: CalculatorRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CalculatorUiState())
    val uiState: StateFlow<CalculatorUiState> = _uiState.asStateFlow()

    private val _effect = MutableSharedFlow<CalculatorEffect>()
    val effect: SharedFlow<CalculatorEffect> = _effect.asSharedFlow()

    private val exceptionHandler = CoroutineExceptionHandler { _, _ ->
        viewModelScope.launch {
            _effect.emit(
                CalculatorEffect.ShowErrorSnackbar(
                    message = UiText.StringResource(R.string.common_error_text),
                    action = UiText.StringResource(R.string.common_error_action_text),
                )
            )
        }
    }

    init {
        prepareUiState()
    }

    fun onCalculateClick() {
        hideKeyboard()

        viewModelScope.launch(exceptionHandler) {
            updateFocusedOctetIndexIfCan(index = null)

            val currentOctets: List<Int> = uiState.value.octets.map { octet ->
                if (octet.value.text.isEmpty()) {
                    octet.placeholder.toInt()
                } else {
                    octet.value.text.toInt()
                }
            }

            val currentCIDR: Int = if (uiState.value.cidr?.value.isNullOrEmpty()) {
                CIDR_PREFIX_PLACEHOLDER.toInt()
            } else {
                uiState.value.cidr!!.value.toInt()
            }

            _uiState.update { state ->
                state.copy(
                    calculations = calculatorRepository.getCalculationList(
                        currentOctets = currentOctets,
                        currentCIDR = currentCIDR,
                    ).map { it.asUiModel() },
                    isSharingAvailable = true,
                )
            }
        }
    }

    fun onOctetChange(index: Int, value: TextFieldValue) {
        val oldInputValues = uiState.value.getInputValues()
        val oldValue = uiState.value.octets[index].value
        val oldText = oldValue.text
        val newText = value.text

        when {
            newText == oldText -> updateOctetValue(index, value)

            newText.isEmpty() && index > FIRST_OCTET_INDEX -> {
                clearOctetAndFocusPrevious(index, value)
            }

            newText.isEmpty() -> updateOctetValue(index, value)

            newText.all(Char::isDigit) -> onOctetDigitsChange(index, oldText, value)

            newText == oldText + DOT_SYMBOL -> focusOctetAtEnd(index + 1)

            else -> pasteAddressIfCan(index, getInsertedText(oldValue, newText))
        }

        disableSharingIfInputChanged(oldInputValues)
    }

    fun onOctetNextImeActionClick(index: Int) {
        if (index == FOURTH_OCTET_INDEX) {
            updateFocusedOctetIndexIfCan(index = null)
            hideKeyboard()
        } else {
            focusOctetAtEnd(index + 1)
        }
    }

    fun onOctetFocusChange(index: Int) {
        updateFocusedOctetIndexIfCan(index = index)
    }

    fun onScreenStop() {
        updateFocusedOctetIndexIfCan(index = null)
    }

    fun onOctetBackspace(index: Int) {
        if (index <= FIRST_OCTET_INDEX) {
            if (uiState.value.octets[index].value.text.isEmpty()) {
                updateFocusedOctetIndexIfCan(index = null)
                hideKeyboard()
            }
            return
        }

        focusOctetAtEnd(index - 1)
    }

    fun onCIDRClick() {
        updateFocusedOctetIndexIfCan(index = null)
        updateCIDRPrefixListOpeningState(isOpening = true)
    }

    fun onSubnetMaskItemClick(cidrValue: Int) {
        val oldInputValues = uiState.value.getInputValues()

        _uiState.update { state ->
            state.copy(
                cidr = state.cidr?.copy(value = cidrValue.toString()),
                isSubnetMaskListOpening = false,
            )
        }

        disableSharingIfInputChanged(oldInputValues)
    }

    fun onSubnetMaskListDialogDismissRequest() {
        updateCIDRPrefixListOpeningState(isOpening = false)
    }

    private fun updateOctetValue(index: Int, value: TextFieldValue) {
        _uiState.update { state ->
            val newOctets = state.octets.toMutableList()
            newOctets[index] = newOctets[index].copy(value = value)
            state.copy(octets = newOctets)
        }
    }

    private fun updateFocusedOctetIndexIfCan(index: Int?) {
        if (index == null || index in FIRST_OCTET_INDEX..FOURTH_OCTET_INDEX) {
            _uiState.update { state ->
                state.copy(focusedOctetIndex = index)
            }
        }
    }

    private fun focusOctetAtEnd(index: Int) {
        if (index !in FIRST_OCTET_INDEX..FOURTH_OCTET_INDEX) return

        _uiState.update { state ->
            val newOctets = state.octets.toMutableList()
            val octet = newOctets[index]

            newOctets[index] = octet.copy(
                value = octet.value.copy(
                    selection = TextRange(octet.value.text.length),
                ),
            )

            state.copy(
                octets = newOctets,
                focusedOctetIndex = index,
            )
        }
    }

    private fun onOctetDigitsChange(index: Int, oldText: String, value: TextFieldValue) {
        when {
            isValidOctet(value.text) -> updateOctetValue(index, value)

            isSymbolAppendedToEnd(oldText, value) && isNextOctetEmpty(index) -> {
                transferLastSymbolToNextOctet(index, value.text)
            }

            value.text.length < oldText.length -> {
                val valueWithoutLeadingZeros = removeLeadingZeros(value)

                if (isValidOctet(valueWithoutLeadingZeros.text)) {
                    updateOctetValue(index, valueWithoutLeadingZeros)
                }
            }
        }
    }

    private fun removeLeadingZeros(value: TextFieldValue): TextFieldValue {
        val text = value.text.trimStart(ZERO_SYMBOL).ifEmpty { ZERO_SYMBOL.toString() }
        val removedLength = value.text.length - text.length

        return value.copy(
            text = text,
            selection = TextRange(
                start = (value.selection.start - removedLength).coerceAtLeast(0),
                end = (value.selection.end - removedLength).coerceAtLeast(0),
            ),
        )
    }

    private fun isValidOctet(text: String): Boolean {
        val octetValue = text.toIntOrNull() ?: return false

        return text.all(Char::isDigit) &&
                text.length <= MAX_OCTET_LENGTH &&
                !hasLeadingZero(text) &&
                octetValue <= MAX_OCTET_VALUE
    }

    private fun hasLeadingZero(text: String): Boolean {
        return text.length >= 2 && text.first() == ZERO_SYMBOL
    }

    private fun isSymbolAppendedToEnd(oldText: String, value: TextFieldValue): Boolean {
        return value.text.length == oldText.length + 1 &&
                value.text.startsWith(oldText) &&
                value.selection.collapsed &&
                value.selection.end == value.text.length
    }

    private fun isNextOctetEmpty(index: Int): Boolean {
        val nextOctet = uiState.value.octets.getOrNull(index + 1) ?: return false

        return nextOctet.value.text.isEmpty()
    }

    private fun getInsertedText(oldValue: TextFieldValue, newText: String): String {
        val oldText = oldValue.text
        val textBeforeSelection = oldText.take(oldValue.selection.min)
        val textAfterSelection = oldText.drop(oldValue.selection.max)
        val insertedTextEnd = newText.length - textAfterSelection.length
        val isSelectionReplaced = insertedTextEnd >= textBeforeSelection.length &&
                newText.startsWith(textBeforeSelection) &&
                newText.endsWith(textAfterSelection)

        if (isSelectionReplaced) {
            return newText.substring(textBeforeSelection.length, insertedTextEnd)
        }

        val prefixLength = oldText.commonPrefixWith(newText).length
        val suffixLength = oldText.substring(prefixLength)
            .commonSuffixWith(newText.substring(prefixLength))
            .length

        return newText.substring(prefixLength, newText.length - suffixLength)
    }

    private fun pasteAddressIfCan(index: Int, text: String) {
        val trimmedText = text.trim()
        val pastedOctets = trimmedText.substringBefore(CIDR_DELIMITER).split(DOT_SYMBOL)
        val pastedCIDR = trimmedText.substringAfter(CIDR_DELIMITER, missingDelimiterValue = "")
        val startIndex = if (pastedOctets.size == OCTET_COUNT) FIRST_OCTET_INDEX else index
        val lastIndex = startIndex + pastedOctets.lastIndex

        val isValidAddress = pastedOctets.size > 1 &&
                lastIndex <= FOURTH_OCTET_INDEX &&
                pastedOctets.all(::isValidOctet)
        val isValidCIDR = pastedCIDR.isEmpty() || isValidCIDR(pastedCIDR)

        if (!isValidAddress || !isValidCIDR) return

        _uiState.update { state ->
            val newOctets = state.octets.toMutableList()

            pastedOctets.forEachIndexed { offset, octetText ->
                newOctets[startIndex + offset] = newOctets[startIndex + offset].copy(
                    value = TextFieldValue(
                        text = octetText,
                        selection = TextRange(octetText.length),
                    ),
                )
            }

            state.copy(
                octets = newOctets,
                cidr = if (pastedCIDR.isEmpty()) {
                    state.cidr
                } else {
                    state.cidr?.copy(value = pastedCIDR.toInt().toString())
                },
                focusedOctetIndex = lastIndex,
            )
        }
    }

    private fun isValidCIDR(text: String): Boolean {
        val cidrValue = text.toIntOrNull() ?: return false

        return text.all(Char::isDigit) && cidrValue <= MAX_CIDR_VALUE
    }

    private fun CalculatorUiState.getInputValues(): List<String> {
        return octets.map { it.value.text } + cidr?.value.orEmpty()
    }

    private fun disableSharingIfInputChanged(oldInputValues: List<String>) {
        if (uiState.value.getInputValues() == oldInputValues) return

        _uiState.update { state ->
            state.copy(isSharingAvailable = false)
        }
    }

    private fun transferLastSymbolToNextOctet(index: Int, text: String) {
        if (index >= FOURTH_OCTET_INDEX) return

        _uiState.update { state ->
            val newOctets = state.octets.toMutableList()
            val lastChar = text.last().toString()

            newOctets[index] = newOctets[index].copy(
                value = TextFieldValue(
                    text = text.dropLast(1),
                    selection = TextRange(text.length - 1),
                ),
            )

            newOctets[index + 1] = newOctets[index + 1].copy(
                value = TextFieldValue(
                    text = lastChar,
                    selection = TextRange(lastChar.length),
                ),
            )

            state.copy(
                octets = newOctets,
                focusedOctetIndex = index + 1,
            )
        }
    }

    private fun clearOctetAndFocusPrevious(
        index: Int,
        value: TextFieldValue,
    ) {
        val previousIndex = index - 1

        _uiState.update { state ->
            val newOctets = state.octets.toMutableList()

            newOctets[index] = newOctets[index].copy(value = value)

            val previousOctet = newOctets[previousIndex]
            newOctets[previousIndex] = previousOctet.copy(
                value = previousOctet.value.copy(
                    selection = TextRange(previousOctet.value.text.length),
                ),
            )

            state.copy(
                octets = newOctets,
                focusedOctetIndex = previousIndex,
            )
        }
    }

    private fun hideKeyboard() {
        viewModelScope.launch {
            _effect.emit(CalculatorEffect.HideKeyboard)
        }
    }

    private fun getPreparedOctets(): List<OctetUiModel> {
        return listOf(
            OctetUiModel(
                placeholder = FIRST_OCTET_PLACEHOLDER,
                value = TextFieldValue(
                    text = String.empty,
                    selection = TextRange.Zero,
                ),
            ),
            OctetUiModel(
                placeholder = SECOND_OCTET_PLACEHOLDER,
                value = TextFieldValue(
                    text = String.empty,
                    selection = TextRange.Zero,
                ),
            ),
            OctetUiModel(
                placeholder = THIRD_AND_FOURTH_OCTETS_PLACEHOLDER,
                value = TextFieldValue(
                    text = String.empty,
                    selection = TextRange.Zero,
                ),
            ),
            OctetUiModel(
                placeholder = THIRD_AND_FOURTH_OCTETS_PLACEHOLDER,
                value = TextFieldValue(
                    text = String.empty,
                    selection = TextRange.Zero,
                ),
            ),
        )
    }

    private fun prepareUiState() {
        if (_uiState.value.octets.isNotEmpty() && _uiState.value.cidr != null) return

        _uiState.update { state ->
            state.copy(
                octets = getPreparedOctets(),
                cidr = CIDRUiModel(
                    placeholder = CIDR_PREFIX_PLACEHOLDER,
                    value = String.empty,
                ),
            )
        }
    }

    private fun updateCIDRPrefixListOpeningState(isOpening: Boolean) {
        _uiState.update { state ->
            state.copy(isSubnetMaskListOpening = isOpening)
        }
    }
}