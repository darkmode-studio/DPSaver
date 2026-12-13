#!/data/data/com.termux/files/usr/bin/bash
set -e
pkg update -y
pkg install -y nodejs-lts git
npm install
echo "Starting DPSaver Companion Bridge on http://127.0.0.1:3847 ..."
node index.mjs
