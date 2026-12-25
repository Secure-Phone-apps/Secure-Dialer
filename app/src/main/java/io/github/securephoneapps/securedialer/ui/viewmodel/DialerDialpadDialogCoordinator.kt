/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.viewmodel

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import io.github.securephoneapps.securedialer.ContactCache
import io.github.securephoneapps.securedialer.DialerRepository
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.model.LabeledNumber
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal object DialerDialpadDialogCoordinator {

    fun sanitizeTextFieldValue(newValue: TextFieldValue): TextFieldValue {
        val text = newValue.text
        val safeStart = newValue.selection.min.coerceIn(0, text.length)
        val safeEnd = newValue.selection.max.coerceIn(0, text.length)
        return if (safeStart != newValue.selection.start || safeEnd != newValue.selection.end) {
            newValue.copy(selection = TextRange(safeStart, safeEnd))
        } else {
            newValue
        }
    }

    fun computeInsertDigit(current: TextFieldValue, digit: String): TextFieldValue {
        val text = current.text
        val start = current.selection.min.coerceIn(0, text.length)
        val end = current.selection.max.coerceIn(0, text.length)
        val newText = text.replaceRange(start, end, digit)
        val newCursorPos = (start + digit.length).coerceIn(0, newText.length)
        return TextFieldValue(text = newText, selection = TextRange(newCursorPos))
    }

    fun computeBackspace(current: TextFieldValue): TextFieldValue? {
        val text = current.text
        if (text.isEmpty()) return null

        val start = current.selection.min.coerceIn(0, text.length)
        val end = current.selection.max.coerceIn(0, text.length)

        return if (start != end) {
            val newText = text.removeRange(start, end)
            TextFieldValue(text = newText, selection = TextRange(start.coerceIn(0, newText.length)))
        } else if (start > 0) {
            val newText = text.removeRange(start - 1, start)
            TextFieldValue(text = newText, selection = TextRange((start - 1).coerceIn(0, newText.length)))
        } else {
            null
        }
    }

    fun openAddContactWithNumber(vm: DialerViewModel, number: String) {
        vm.newContactName.value = ""
        vm.newContactNumber.value = number
        vm.newContactLabel.value = "Mobile"
        vm.newContactEmail.value = ""
        vm.isAddContactDialogVisible.value = true
    }

    fun openAddToExistingContactWithNumber(vm: DialerViewModel, number: String, contact: Contact) {
        val currentNumbers = contact.getAllNumbers().toMutableList()
        val cleanNumber = number.filter { it.isDigit() || it == '+' }
        if (!currentNumbers.any { it.number.filter { c -> c.isDigit() || c == '+' } == cleanNumber }) {
            currentNumbers.add(LabeledNumber(number = number, label = "Mobile"))
        }
        val updatedContact = contact.copy(numbers = currentNumbers)
        populateAndOpenEditContactDialog(vm, updatedContact)
    }

    fun openEditContactForCallRecord(
        vm: DialerViewModel,
        repository: DialerRepository,
        scope: CoroutineScope,
        number: String,
        fallbackName: String,
        matchedContactHint: Contact?
    ) {
        val immediate = matchedContactHint ?: ContactCache.getContact(number)
        if (immediate != null) {
            populateAndOpenEditContactDialog(vm, immediate)
            return
        }
        scope.launch {
            val resolved = repository.resolveContactByNumber(number, fallbackName)
            if (resolved != null) {
                populateAndOpenEditContactDialog(vm, resolved)
            } else {
                openAddContactWithNumber(vm, number)
                if (fallbackName.isNotBlank() && fallbackName != number && fallbackName != "Unknown") {
                    vm.newContactName.value = fallbackName
                }
            }
        }
    }

    fun populateAndOpenEditContactDialog(vm: DialerViewModel, contact: Contact) {
        vm.oldContactToEdit.value = contact
        vm.editContactName.value = contact.name
        vm.editContactNumber.value = contact.number
        vm.editContactLabel.value = contact.label
        vm.editContactEmail.value = contact.email
        vm.isEditContactDialogVisible.value = true
    }
}
