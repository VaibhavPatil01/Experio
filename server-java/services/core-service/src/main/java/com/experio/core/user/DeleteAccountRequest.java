package com.experio.core.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The current password, to confirm that the account owner really wants this. */
record DeleteAccountRequest(@NotBlank @Size(max = 128) String password) {
}
