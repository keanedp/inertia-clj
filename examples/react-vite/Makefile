# Run each target in its own terminal.
#   make vite              Vite dev server on :5173
#   make server            app on http://localhost:3000
#   make server SSR=1      same, with SSR for pages that opt in
# Variables given on the command line reach the recipe's environment,
# so this works the same from PowerShell, cmd and Unix shells.

.PHONY: vite server

vite: node_modules
	npm run dev

server:
	clojure -M:run

node_modules: package.json
	npm install
