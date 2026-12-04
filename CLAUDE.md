# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

inertia-clj is a Ring middleware that implements the server side of the Inertia.js v3 protocol. Its only runtime dependency is jsonista. It is a library, not an app: `examples/react-vite` is the runnable app.

## Commands

```
clojure -M:test                                   # all tests (cognitect test-runner)
clojure -M:test -n inertia.page-test              # one namespace
clojure -M:test -v inertia.page-test/some-test    # one test var
clojure -T:build jar                              # target/inertia-clj-<version>.jar
clojure -T:build deploy                           # jar + publish to Clojars (needs CLOJARS_USERNAME/CLOJARS_PASSWORD)
clojure -X:codox                                  # docs site into target/doc
```

On Windows the Clojure CLI is a PowerShell module, so run these from PowerShell, not cmd or sh. The example's Makefile handles this already. There is no linter configured.

Example app, run from `examples/react-vite` (it depends on the library via `:local/root "../.."`):

```
make vite            # Vite on :5173
make server          # Reitit + Jetty app on :3000; SSR=1 enables SSR
```

## Architecture

The request flow runs through four namespaces:

- **`inertia.core`** is the public API. Handlers return `render` or `location`, which are plain Ring response maps marked with a namespaced key (`:inertia/render`, `:inertia/location`, defined in `middleware`). The prop constructors are aliases to `inertia.props`, defined with the private `defalias` macro so their docstrings and arglists carry over. Use `defalias` for any new alias, or it shows up undocumented in Codox.
- **`inertia.middleware/wrap-inertia`** supports both sync and async Ring arities. It returns 409 on GET when the asset version differs, handing the incoming `:flash` back so ring's flash middleware keeps it. Then `finalize` turns the marker keys into HTML or JSON, rewrites redirects (302→303 after PUT/PATCH/DELETE; a `#fragment` target becomes 409 + `X-Inertia-Redirect`), and adds `Vary: X-Inertia`. Headers on the response are matched case-insensitively. On the request, headers are read as lowercase keys, following Ring's convention.
- **`inertia.page/build-page`** is pure and holds all the protocol logic. It merges `errors` (always an `always` prop), shared props and page props, decides per prop whether to include, defer, hold (once) or skip it based on the partial-reload headers, and emits the metadata keys (`deferredProps`, `mergeProps`, `matchPropsOn`, `scrollProps`, `onceProps`, `sharedProps`, `liveProps`). `liveProps` lists every live prop on every response, sent or not, so deferred and optional live props subscribe before their value arrives. Prop fns are called only when the prop is actually sent. Dot paths in `only`/`except` resolve only the selected branch.
- **`inertia.props`**: every prop is coerced to a `Prop` record `{:value .. :attrs ..}`. Constructors only add attrs, which is why they compose (`(merge (defer f))`). `defer` and `optional` throw unless given a fn.

Supporting namespaces: `inertia.ssr` POSTs the page JSON to the SSR server over a forced HTTP/1.1 client (the default h2c upgrade hangs against Node), and any failure returns nil so rendering falls back to client-side. `inertia.html` builds the `<script data-page=.. type="application/json">` element; JSON in it is escaped with `\u` sequences, not HTML entities. `inertia.testing` is public API for users' tests, not this repo's test helpers.

Protocol coverage, meaning what is and isn't implemented yet, is listed in `doc/06-protocol-coverage.md`. Update it when adding protocol features.

## Branches

Work goes on a branch, not on `main`. Name feature branches `feature/<topic>` and bug-fix branches `fix/<topic>`, e.g. `feature/live-props` or `fix/redirect-status`.

## Releasing

Users install from Clojars as `io.github.keanedp/inertia-clj`; the docs show only the Clojars coordinates (deps.edn and Leiningen), not a git dependency. A release is: set `version` in `build.clj` and in the install snippets in `README.md` and `doc/01-getting-started.md`, commit, tag that commit `v<version>`, push `main` and the tag. `.github/workflows/release.yml` fails unless the tag equals `v` + the `build.clj` version, then runs the tests and runs `deploy` with the repo's Clojars secrets. A published Clojars version can't be replaced, so pushing a release tag is irreversible: confirm with the user first.

## Docs

The guides live in `doc/` and are published by `.github/workflows/docs.yml` to GitHub Pages on push to `main`. The README is a short landing page that links to the site, so keep the detailed content in `doc/`. The page order is set by the numeric filename prefixes for Codox and by `doc/cljdoc.edn` for cljdoc, so keep both in sync. `doc-theme/` is a Codox theme on the `:codox` classpath that widens the default 680px content column.
