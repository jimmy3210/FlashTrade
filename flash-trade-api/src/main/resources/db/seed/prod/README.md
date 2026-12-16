Production-specific repeatable seed scripts belong in this directory.

The shared broker catalog and API limit seeds are in `../common`. The initial
super-admin is provisioned separately through the one-time deployment bootstrap,
not through a SQL seed.
