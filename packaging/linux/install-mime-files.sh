#!/usr/bin/env bash
# Copies PurplePlatypus's file-type definition and document icons into a package tree
# (used by .github/workflows/package.yml for both the .deb and the .rpm).
#
#   install-mime-files.sh PACKAGE_ROOT DOC_ICON TEXTBUNDLE_ICON
#
# PACKAGE_ROOT       the unpacked package ("/" of the target system)
# DOC_ICON           256x256 PNG for Markdown documents (packaging/linux/text-markdown-256.png,
#                    a scaled copy of app/src/main/resources/doc_icon_256.png, which is 1024x1024)
# TEXTBUNDLE_ICON    256x256 PNG for TextBundle and TextPack documents
#
# Icons go to hicolor/256x256/mimetypes under the names the desktop looks for. text-markdown
# is the name icon themes use for Markdown files; themes that have their own (such as Breeze)
# show theirs, and the others show this one.
set -euo pipefail

root="$1"
doc_icon="$2"
bundle_icon="$3"
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

mime_dir="$root/usr/share/mime/packages"
icon_dir="$root/usr/share/icons/hicolor/256x256/mimetypes"
mkdir -p "$mime_dir" "$icon_dir"

install -m 644 "$here/purpleplatypus-mime.xml" "$mime_dir/purpleplatypus.xml"
install -m 644 "$doc_icon" "$icon_dir/text-markdown.png"
install -m 644 "$bundle_icon" "$icon_dir/application-x-textbundle.png"
install -m 644 "$bundle_icon" "$icon_dir/application-x-textpack.png"
