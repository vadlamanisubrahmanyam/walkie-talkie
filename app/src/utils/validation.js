// Shared validation for anything typed into a text box in this app.

const NAME_PATTERN = /^[a-zA-Z0-9][a-zA-Z0-9 '\-_.]*$/;

const CHANNEL_NAME_MIN = 2;
const CHANNEL_NAME_MAX = 30;

const USER_NAME_MIN = 2;
const USER_NAME_MAX = 20;

export const INVITE_CODE_LENGTH = 6;
// Must match the alphabet used in generateInviteCode() (firestoreService.js) —
// no 0/O/1/I, to avoid ambiguous codes read out loud or handwritten.
export const INVITE_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
const INVITE_CODE_PATTERN = new RegExp(`^[${INVITE_CODE_ALPHABET}]+$`);

// Collapse runs of whitespace so "  Family   Group " becomes "Family Group".
function tidy(raw) {
  return String(raw ?? "").replace(/\s+/g, " ").trim();
}

function validateName(raw, label, min, max) {
  const name = tidy(raw);
  if (name.length === 0) return { valid: false, error: `Enter ${label}.` };
  if (name.length < min) return { valid: false, error: `Must be at least ${min} characters.` };
  if (name.length > max) return { valid: false, error: `Must be ${max} characters or fewer.` };
  if (!NAME_PATTERN.test(name)) {
    return { valid: false, error: "Use letters, numbers and spaces (start with a letter or number)." };
  }
  return { valid: true, value: name };
}

export function validateChannelName(raw) {
  return validateName(raw, "a channel name", CHANNEL_NAME_MIN, CHANNEL_NAME_MAX);
}

export function validateUserName(raw) {
  return validateName(raw, "your name", USER_NAME_MIN, USER_NAME_MAX);
}

// Normalises what people actually type: lower case, spaces and dashes are
// accepted; anything outside the alphabet is explained by validateInviteCode.
export function normalizeInviteCode(raw) {
  return String(raw ?? "")
    .toUpperCase()
    .replace(/[\s-]/g, "");
}

export function validateInviteCode(raw) {
  const code = normalizeInviteCode(raw);
  if (code.length === 0) return { valid: false, error: "Enter an invite code." };
  if (code.length !== INVITE_CODE_LENGTH) {
    return { valid: false, error: `Invite codes are ${INVITE_CODE_LENGTH} characters (you typed ${code.length}).` };
  }
  if (!INVITE_CODE_PATTERN.test(code)) {
    return { valid: false, error: "Invite codes never contain 0, 1, O or I — check the code and try again." };
  }
  return { valid: true, value: code };
}
