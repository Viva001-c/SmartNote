# Smart Notes — build & install guide

This folder is a complete Android app project. You don't need a computer —
GitHub's free servers will build the installable app (APK) for you.

## What the app does
- 🎤 Speak and it types what you say (works offline once your phone's
  offline speech pack is downloaded — see step 6 below)
- 📷 Scan handwritten or printed text with the camera (fully offline,
  powered by Google ML Kit)
- Rich text editing: bold, italic, underline, strikethrough, font size,
  text color, highlight, alignment, headings, bullet/numbered lists,
  indent, line spacing, find & replace, undo/redo, word count, inserting
  images, and inserting simple tables
- Export everything to a real Microsoft Word (.docx) file, formatting
  included

## Step 1 — Create a free GitHub account
Go to github.com in your phone browser and sign up (just an email and
password).

## Step 2 — Create a new repository
1. Tap the **+** icon → **New repository**.
2. Name it `SmartNotes`.
3. Keep it **Public** (required for the free build minutes).
4. Tap **Create repository**.

## Step 3 — Upload this project
1. On your new repository page, tap **Add file → Upload files**.
2. Upload every file and folder from this project, keeping the same
   folder structure (the `.github/workflows/build.yml` file especially
   must stay inside `.github/workflows/`).
   - Tip: if GitHub's upload page won't let you upload folders directly
     from your phone browser, zip the project on your phone first is
     not needed — GitHub's web uploader accepts drag-and-drop of whole
     folders on desktop, but on mobile you may need to upload file by
     file. If that's painful, ask a cybercafé or a friend's PC to help
     with just this one upload step — it's a one-time task.
3. Commit the files to the `main` branch.

## Step 4 — Let GitHub build the APK
1. Go to the **Actions** tab of your repository.
2. You should see a workflow called **Build APK** running automatically
   (it starts the moment you upload files to `main`).
3. Wait 3–8 minutes for it to finish (green checkmark).

## Step 5 — Download the APK
1. Still in the **Actions** tab, tap the finished build run.
2. Scroll down to **Artifacts** and tap **SmartNotes-debug-apk** to
   download it as a zip.
3. Unzip it on your phone (most file manager apps can do this) to get
   `app-debug.apk`.

## Step 6 — Install it on your phone
1. Tap the `.apk` file in your file manager.
2. Android will warn about "unknown sources" — go to Settings when
   prompted and allow installs from your browser/file manager (one-time
   setting).
3. Tap **Install**.

## Step 7 (recommended) — Download the offline speech pack
So dictation works without data/wifi:
1. Open your phone's **Settings**.
2. Go to **System → Languages & input → On-device speech recognition**
   (menu names vary slightly by phone brand).
3. Download your language's offline pack.

ML Kit's text scanner downloads its small model automatically the first
time you use the Scan button, then works offline after that.

## If the build fails
Open the **Actions** tab, tap the failed run, and read the red error
text — it will usually point to a missing file or a typo introduced
during upload. Paste that error back to me and I'll help you fix it.
