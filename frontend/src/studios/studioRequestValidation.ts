import type {
  CreateStudioRequestPayload,
  RejectStudioRequestPayload,
  StudioRequestState,
} from "../api/studioRequestClient.ts";
import { containsControlChar } from "../components/studioFormValidation.ts";

export const STUDIO_REQUEST_NOTE_MAX_LENGTH = 1000;
export const STUDIO_SHARED_REJECTION_REASON_MAX_LENGTH = 500;
export const STUDIO_PRIVATE_REJECTION_REASON_MAX_LENGTH = 1000;

export const STUDIO_REQUEST_STATE_BADGE_CLASSES: Record<StudioRequestState, string> = {
  PENDING: "border-amber-400/40 bg-amber-500/15 text-amber-200",
  APPROVED: "border-emerald-400/40 bg-emerald-500/15 text-emerald-200",
  REJECTED: "border-rose-400/40 bg-rose-500/15 text-rose-200",
  CANCELLED: "border-slate-500/40 bg-slate-700/30 text-slate-300",
};

function normalizeOptionalMultiline(value: string): string {
  return value.replace(/\r\n?/g, "\n").trim();
}

export function validateStudioRequestNote(requestNote: string): string | null {
  if (containsControlChar(requestNote, true)) {
    return "Note to admins must not contain disallowed control characters.";
  }
  if (requestNote.length > STUDIO_REQUEST_NOTE_MAX_LENGTH) {
    return `Note to admins must be ${STUDIO_REQUEST_NOTE_MAX_LENGTH} characters or fewer.`;
  }
  return null;
}

export function validateSharedRejectionReason(sharedReason: string): string | null {
  if (containsControlChar(sharedReason, true)) {
    return "Reason shared with requester must not contain disallowed control characters.";
  }
  if (sharedReason.length > STUDIO_SHARED_REJECTION_REASON_MAX_LENGTH) {
    return `Reason shared with requester must be ${STUDIO_SHARED_REJECTION_REASON_MAX_LENGTH} characters or fewer.`;
  }
  return null;
}

export function validatePrivateRejectionReason(privateReason: string): string | null {
  if (containsControlChar(privateReason, true)) {
    return "Private admin note must not contain disallowed control characters.";
  }
  if (privateReason.length > STUDIO_PRIVATE_REJECTION_REASON_MAX_LENGTH) {
    return `Private admin note must be ${STUDIO_PRIVATE_REJECTION_REASON_MAX_LENGTH} characters or fewer.`;
  }
  return null;
}

export function buildCreateStudioRequestPayload(
  displayName: string,
  alias: string,
  description: string,
  requestNote: string,
): CreateStudioRequestPayload {
  const trimmedDisplayName = displayName.trim();
  const normalizedDescription = normalizeOptionalMultiline(description);
  const normalizedNote = normalizeOptionalMultiline(requestNote);
  return {
    displayName: trimmedDisplayName,
    alias,
    ...(normalizedDescription.length > 0 ? { description: normalizedDescription } : {}),
    ...(normalizedNote.length > 0 ? { requestNote: normalizedNote } : {}),
  };
}

export function buildRejectStudioRequestPayload(
  sharedReason: string,
  privateReason: string,
): RejectStudioRequestPayload {
  const normalizedShared = normalizeOptionalMultiline(sharedReason);
  const normalizedPrivate = normalizeOptionalMultiline(privateReason);
  return {
    ...(normalizedShared.length > 0 ? { sharedReason: normalizedShared } : {}),
    ...(normalizedPrivate.length > 0 ? { privateReason: normalizedPrivate } : {}),
  };
}
