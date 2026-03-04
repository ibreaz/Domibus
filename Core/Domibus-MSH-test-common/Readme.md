This module contains test‑support utilities used during Domibus automated testing. The classes here are not included in any production build and are never executed in a runtime environment.

Purpose of this module
The utilities in this module help instantiate and manipulate POJOs for unit and integration tests. Some of these helpers rely on Java reflection to access private fields or methods in order to simplify test setup and object population.

Reflective access
Certain classes intentionally call setAccessible(true) to allow reflective access to non‑public members. This is safe and intentional, because:
the code runs only in test scope
it is not packaged in Domibus distributions
it cannot be triggered by external input
it does not affect production security or behavior

Static analysis tools may flag this pattern as “Access Specifier Manipulation,” but in this context it is expected and controlled.

Production impact
There is no impact on Domibus runtime.
No code from this module is deployed, and no reflective access escapes the test environment.