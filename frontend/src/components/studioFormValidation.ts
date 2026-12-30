import type { CreateStudioRequest } from "../api/studioClient.ts";

export const STUDIO_DISPLAY_NAME_MAX_LENGTH = 120;
export const STUDIO_DESCRIPTION_MAX_LENGTH = 2000;
export const STUDIO_OWNER_EMAIL_MAX_LENGTH = 254;

function isDisallowedControlChar(code: number, allowLineBreaks: boolean): boolean {
  if (allowLineBreaks && (code === 0x0a || code === 0x0d)) {
    return false;
  }
  return (
    code <= 0x1f ||
    (code >= 0x7f && code <= 0x9f) ||
    code === 0x061c ||
    (code >= 0x200e && code <= 0x200f) ||
    (code >= 0x2028 && code <= 0x202e) ||
    (code >= 0x2066 && code <= 0x2069)
  );
}

export function containsControlChar(value: string, allowLineBreaks = false): boolean {
  for (let index = 0; index < value.length; index += 1) {
    if (isDisallowedControlChar(value.charCodeAt(index), allowLineBreaks)) {
      return true;
    }
  }
  return false;
}

export function validateStudioDisplayName(displayName: string): string | null {
  if (containsControlChar(displayName)) {
    return "Studio display name must be a single line without control characters.";
  }
  const trimmed = displayName.trim();
  if (trimmed.length === 0) {
    return "Studio display name is required.";
  }
  if (displayName.length > STUDIO_DISPLAY_NAME_MAX_LENGTH) {
    return `Studio display name must be ${STUDIO_DISPLAY_NAME_MAX_LENGTH} characters or fewer.`;
  }
  return null;
}

export function validateStudioDescription(description: string): string | null {
  if (containsControlChar(description, true)) {
    return "Studio description must not contain disallowed control characters.";
  }
  if (description.length > STUDIO_DESCRIPTION_MAX_LENGTH) {
    return `Studio description must be ${STUDIO_DESCRIPTION_MAX_LENGTH} characters or fewer.`;
  }
  return null;
}

export function validateStudioOwnerEmail(ownerEmail: string): string | null {
  if (containsControlChar(ownerEmail)) {
    return "Enter a valid email address.";
  }
  const trimmed = ownerEmail.trim();
  if (trimmed.length === 0) {
    return null;
  }
  if (trimmed.length > STUDIO_OWNER_EMAIL_MAX_LENGTH || /\s/.test(trimmed)) {
    return "Enter a valid email address.";
  }
  const atIndex = trimmed.indexOf("@");
  if (atIndex <= 0 || atIndex !== trimmed.lastIndexOf("@")) {
    return "Enter a valid email address.";
  }
  const domain = trimmed.slice(atIndex + 1);
  const dotIndex = domain.indexOf(".");
  if (dotIndex <= 0 || domain.endsWith(".") || domain.includes("..")) {
    return "Enter a valid email address.";
  }
  return null;
}

export function buildCreateStudioRequest(
  displayName: string,
  alias: string,
  description: string,
  ownerEmail: string,
  isInstanceAdmin: boolean,
  inviteToken?: string | null,
): CreateStudioRequest {
  const trimmedDisplayName = displayName.trim();
  const trimmedDescription = description.replace(/\r\n?/g, "\n").trim();
  const trimmedOwnerEmail = ownerEmail.trim().toLowerCase();
  const trimmedInviteToken = inviteToken?.trim() ?? "";
  const hasInviteToken = trimmedInviteToken.length > 0;
  return {
    displayName: trimmedDisplayName,
    alias,
    ...(trimmedDescription.length > 0 ? { description: trimmedDescription } : {}),
    ...(hasInviteToken
      ? { inviteToken: trimmedInviteToken }
      : isInstanceAdmin && trimmedOwnerEmail.length > 0
        ? { ownerEmail: trimmedOwnerEmail }
        : {}),
  };
}
