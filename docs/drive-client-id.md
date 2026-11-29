# Your own Google sign-in for Drive backups

Your desktop backs up to Google Drive with rclone. Out of the box, rclone signs in to Google with a shared
"client ID" that every rclone user borrows. Google and rclone are retiring that shared one during 2026, and once
it goes, backups (and restoring onto a new machine) stop with "the Google Drive sign-in stopped working".

The fix is a client ID of your own. It's free, takes about 5 minutes, and is done once. You can do it on the
desktop itself, in Chrome.

## Make the client ID (in a browser signed in to your Google account)

1. Open https://console.cloud.google.com/projectcreate and make a project (any name, e.g. "desktop backup").
2. Open https://console.cloud.google.com/apis/library/drive.googleapis.com and press **Enable**.
3. Open https://console.cloud.google.com/auth/overview and press **Get started**:
   app name anything, your email for support and contact, **Audience: External**.
4. **Audience** page: press **Publish app** (confirm). Leave it unverified; that's fine for your own use.
   (Left in "Testing", Google ends the sign-in every 7 days and backups stop weekly.)
5. **Clients** page: **Create client**, type **Desktop app**, any name. Press **Download JSON** (the secret is shown only once). Keep the page with the client ID and
   secret open.

## Give it to the desktop

Tell Claude "use my own Drive client ID". Claude opens a box on the desktop for the ID and secret (they never go
in the chat), then runs `rclone config reconnect gdrive:` with them: a Google page opens in the desktop's Chrome,
you pick your account, Google shows an "unverified app" warning (it's your own app: **Advanced**, **Go to ...**),
then **Allow**. Your existing backups stay where they are.

Keep the full Drive scope (not "drive.file"): with drive.file, the new sign-in couldn't see the backups the
old one made.
