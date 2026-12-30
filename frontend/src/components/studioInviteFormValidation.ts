import type { CreateStudioInviteRequest } from "../api/studioInviteClient.ts";
import {
  containsControlChar,
  STUDIO_OWNER_EMAIL_MAX_LENGTH,
  validateStudioOwnerEmail,
} from "./studioFormValidation.ts";

export const STUDIO_INVITE_LABEL_MAX_LENGTH = 255;
export const STUDIO_INVITE_EMAIL_MAX_LENGTH = STUDIO_OWNER_EMAIL_MAX_LENGTH;

export function validateStudioInviteLabel(label: string): string | null {
  if (containsControlChar(label)) {
    return "Invite label must be a single line without control characters.";
  }
  const trimmed = label.trim();
  if (trimmed.length === 0) {
    return null;
  }
  if (label.length > STUDIO_INVITE_LABEL_MAX_LENGTH) {
    return `Invite label must be ${STUDIO_INVITE_LABEL_MAX_LENGTH} characters or fewer.`;
  }
  return null;
}

export function validateStudioInviteRestrictedEmail(email: string): string | null {
  return validateStudioOwnerEmail(email);
}

export function buildCreateStudioInviteRequest(
  restrictedEmail: string,
  label: string,
): CreateStudioInviteRequest {
  const trimmedEmail = restrictedEmail.trim().toLowerCase();
  const trimmedLabel = label.trim();
  return {
    ...(trimmedEmail.length > 0 ? { restrictedEmail: trimmedEmail } : {}),
    ...(trimmedLabel.length > 0 ? { label: trimmedLabel } : {}),
  };
}
