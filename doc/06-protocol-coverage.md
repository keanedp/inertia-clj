# Protocol coverage

Supported: the page object, the script-element initial page, asset versioning (409 on GET only, with flash kept), external, fragment and 303 redirects, `Vary: X-Inertia`, partial reloads (`only`, `except`, dot paths, component match), always, optional, deferred, merge, prepend, deep-merge and `matchPropsOn`, reset, once props, scroll props, `sharedProps`, `flash`, history encryption, and SSR.

Not yet supported: live props, Precognition, the infinite-scroll merge-intent header, `preserveBigIntegers`, `rescuedProps`, and error-bag remapping.
