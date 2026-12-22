# Firestore profile write audit

Scope: the existing `users/{uid}` document used by ChatNova profile and user-directory flows.

- Reads are available to authenticated app users, matching the in-app user directory. Profile bio and photo URL are therefore visible to signed-in ChatNova users.
- Creates are owner-only and require immutable UID, name, email, and creation time. The repository also writes optional bio and photo URL fields.
- Updates are owner-only. UID, email, and creation time remain immutable. The only editable fields are name, bio, and photo URL.
- Bio is stored as a string with a 3,000-character server-side cap; the app editor enforces the requested 150-word cap.
- Photo URLs are optional HTTPS strings capped at 2,048 characters.
- Firebase CLI access to the configured project returned HTTP 403 while listing databases, so this local rules file was not deployed or remotely verified.
