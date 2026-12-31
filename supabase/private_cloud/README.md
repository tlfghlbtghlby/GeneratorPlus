# Private-cloud schema (not applied to the central project)

`001_baseline.sql` is what an owner's own Supabase project receives. It must never be placed in `supabase/migrations/`.
It holds the data tables, a read-only mirror of the account (profiles, licenses, accountant_links), the same RLS/trigger guards as the central project, and no access for the public key.
Mirror tables are written only by the central cloud through the service role.
`acc_owner()` does not check auth.sessions here (tokens are short-lived and issued centrally; revocation = flipping `active` in the mirror).

Tests: run `tests/00_stub_auth.sql`, `001_baseline.sql`, `tests/01_seed.sql`, `tests/02_security_checks.sql` on an empty local Postgres and compare each result with the "expect" in its heading.
