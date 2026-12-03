#!/bin/sh

if [ $# -eq 0 ] || [ "$1" != "--version" ]; then
    echo "❌ Error: --version argument is required."
    exit 1
fi

npm install
node change-release-version.js "$@"
# the documentation website is not built here: the release workflow starts the documentation
# workflow once the new install page is pushed
