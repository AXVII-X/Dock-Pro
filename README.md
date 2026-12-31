# Doc Pro
An original offline-first Android document reader, designed for Android. Version 1.4.2 (source project).

## What's new in 1.4.2
- Magnifying-glass Search icon instead of the text Find button in the viewer; search via the keyboard or in-panel icon.
- Full-document search for extractable names, numbers, IDs and keywords. The normalization engine handles case, Unicode presentation forms, whitespace, English/Bengali digits and formatted digit sequences such as 123-456.
- Combines native search bounds with normalized PDF text extraction; some non-native highlight bounds are approximate. Image-only and scanned PDFs still need OCR, which is not included.

## What's new in 1.4.1
- Android 17 target (API 37); Android 8.0+ minimum retained.
- Memory-aware bitmap sizing for PDF viewer, image creation and compression. Android 17 runtime testing is still pending.

## What's new in 1.4
- Find in PDF with match highlighting, count and previous/next results. Android 15+ uses the system search API; older Android uses PDFBox text extraction and approximate bounds. Scanned/image-only pages require OCR (not included). Search depends on the PDF's text encoding.
- A separate PDF Tools screen for images, camera capture, text, merge, extracting a page range, reordering/rotating/removing pages and raster compression. A4/A5/custom size and portrait/landscape are available when creating from images or text.
- Tools create a new PDF using explicitly chosen input files and a system save picker. Camera captures photos; automatic cropping/perspective correction is not included. Split exports one selected range per file. Compression flattens the pages and may remove searchable text, forms, annotations and links; if no size reduction is possible the source is copied. Page imports may not preserve interactive forms, annotations, outlines or signatures.
- Limits: 100 images, 50 merge inputs, up to 2000 pages for editing/merge/compression, 512 MB input or merge total. Encrypted documents are not supported by PDF editing tools.

## Open-source components
PDFBox-Android 2.0.27.0 ([source and Apache-2.0 license](https://github.com/TomRoush/PdfBox-Android)) and AndroidX Core 1.15.0 ([AndroidX source and licenses](https://github.com/androidx/androidx)). Upstream license notices are retained in the packaged resources. The app itself has no advertising, analytics, internet or broad storage permission. Camera uses the system camera via a narrowly scoped FileProvider.

## What it does
- PDF: native Android PDF rendering, a frosted-glass toolbar with icon controls and a page slider, next/previous, swipe navigation when fitted, direct page jump, pinch/double-tap zoom, zoom buttons, zoom lock (retains zoom while paging), fit-to-page, optional inverted-page night mode, last opened page.
- DOCX: read-only text, common bold/italic/underline runs, basic headings, table cells and separate embedded bitmap previews. The reading view does not reproduce Word's pagination, fonts or exact layout.
- DOC: native Java text extraction from supported unencrypted Word 97–2003 OLE/CFB files. Formatting is not preserved.
- Samsung Notes SDOC / SDOCX: **experimental** extraction of recognizable text from XML/text and conservative UTF-16 binary strings, with embedded bitmap previews. Not a faithful note renderer. Handwritten ink, precise objects, modern binary layouts and encrypted notes may not render. Real-device Samsung Notes samples are required for further compatibility testing. The application labels extracted material as a preview.
- PPTX: offline slide-by-slide text and compatible embedded bitmap previews. Original layout, animations, transitions and charts are not faithfully rendered.
- PPT: experimental legacy PowerPoint 97–2003 slide text extraction (no original layout or images).
- XLSX: read-only worksheet previews with named sheets, column and row labels, shared and inline text, numeric values, boolean values, and cached formulas. Formula recalculation, macros, charts and original spreadsheet styling are not implemented. Large worksheets are preview-limited.
- TXT: UTF-8 reading view; Bengali text support for documents with extractable Unicode.
- Modern blue/violet interface, system-default initial theme with a light/dark toggle, recent document library, a collapsible glass-style All File Formats menu with grouped formats, dedicated file lists, file name search and favourites.
- Read-only file access via Android's document picker and optional user-selected folder trees. The app indexes supported filenames and metadata only inside folders you select; it does not request broad storage access. Opened files also appear in their format category. Folder indexing is bounded and may omit inaccessible areas or very large trees. No internet permission, advertising SDK, analytics SDK or all-files permission. The selected document is copied temporarily into the private app cache for reading and deleted on closing or next startup.

This is a standalone original implementation, not a modified copy of the provided PDF Reader Pro APK. It contains no bytecode or resources extracted from the uploaded APK.

## Build for Android
Requires JDK 17, Android SDK 37, Android NDK 27.3.13750724 and Gradle 9.3.1; Android Gradle Plugin 9.1.1. The app uses PDFBox-Android and AndroidX Core for offline PDF tools and camera file sharing. Its small native ABI-check library supports ARM64-v8a (64-bit) and armeabi-v7a (32-bit), with separate APKs. The NDK build uses 16 KB ELF alignment. It targets API 37 and has minSdk 26.

### Android Studio
1. Unzip the archive, open the folder containing settings.gradle in Android Studio.
2. Select a compatible Gradle installation (9.3.1) and JDK 17. Allow Gradle sync to download the required Android Gradle Plugin, SDK and NDK.
3. Use **Build > Build App Bundle(s) / APK(s) > Build APK(s)** (the wording can vary by Studio version), or run `gradle :app:assembleDebug -PdocProAbi=arm64-v8a` for 64-bit or `gradle :app:assembleDebug -PdocProAbi=armeabi-v7a` for 32-bit.
4. Find `app/build/outputs/apk/debug/app-debug.apk` and install it on your phone.

### GitHub Actions (no local Android Studio required)
1. Create a repository (private is fine). Upload the project contents so that `settings.gradle` and `.github/workflows/build-apk.yml` sit at the repository root, not inside an extra folder. On a PC, Git can upload hidden directories.
2. Open the repository's Actions tab, select **Build Doc Pro**, and run the workflow. A push to the main branch also starts the workflow.
3. When the workflow succeeds, open the run and download the artifact **Doc-Pro-1.4.2-ARM-APKs**. Unzip it to get the separate ARM64-v8a and armeabi-v7a debug APKs, or download it from the published GitHub Release after CI succeeds.
4. Allow Android installation from the app that opens the APK if prompted. Disable that permission afterward if you don't usually sideload.
5. For distribution on Google Play, build a signed release Android App Bundle with both ARM ABIs; use your own protected upload key; do not distribute credentials. Debug signing generated on a new CI runner may not match earlier debug builds, so later debug APKs can require reinstalling.

## Verification
- Pure Java core compiled and smoke-tested locally: Word 97–2003 DOC and Word DOCX fixtures (including Bengali Unicode), DOCX table and escaped markup, synthetic SDOC XML and SDOCX binary fixtures, TXT, and rejection of XML DTDs.
- On a full JDK, use `bash tests/run-core-tests.sh`.
- GitHub Actions builds and checks the two APK signatures, ELF architecture and 16 KB alignment, and runs parser and page-range unit tests. Real Android device testing of search and PDF tools is still pending.
- Samsung note test files are synthetic, not exported from a Samsung device. Please supply a representative real SDOC and SDOCX for compatibility work.
- Password-protected PDFs and encrypted/locked Word/Samsung notes are not currently supported.
- PDF Tools support document creation and page-level operations, not direct text editing or annotations. OCR, high-fidelity Word layout, full Samsung ink rendering and continuous multi-page mode are not implemented.

## Format references
- Android PdfRenderer API: https://developer.android.com/reference/android/graphics/pdf/PdfRenderer
- Microsoft Word binary text retrieval: https://learn.microsoft.com/en-us/openspecs/office_file_formats/ms-doc/
- Samsung Notes container notes: https://github.com/bxff/samsung-notes-format/blob/main/RESEARCH.md

These references informed the implementations; this project does not include third-party parser source code.

