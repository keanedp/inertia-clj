# Run each target in its own terminal.
#   make vite              Vite dev server on :5173
#   make server            app on http://localhost:3000
#   make server SSR=1      same, with SSR for pages that opt in
# Variables given on the command line reach the recipe's environment.
# Without make, see the plain commands in the repo README.

.PHONY: vite server

# make runs recipes through sh or cmd. On Windows the official Clojure CLI
# is a PowerShell module that neither can load, so go through PowerShell.
ifeq ($(OS),Windows_NT)
CLOJURE := powershell -NoProfile -Command "clojure -M:run"
else
CLOJURE := clojure -M:run
endif

vite: node_modules/.install-stamp
	npm run dev

server:
	$(CLOJURE)

# The stamp is written only after a successful install, so a failed install
# is retried, and any change to package.json or the lockfile reinstalls.
node_modules/.install-stamp: package.json package-lock.json
	npm install
	node -e "require('fs').writeFileSync('node_modules/.install-stamp', '')"
