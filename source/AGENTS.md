# AGENTS.md for source repo

## Code style

- After if/else statements, always enclose commands into blocks { } even if there is only one command
- New statement on new line
- Preserve existing style of #define-s

## Source files handling

- If you change any H/C/C++ source files, always check the date in `mybuild.h` file, BUILD_DATE (ISO-8601 form YYYY-MM-DD). If the date is older than current day, change it and commit the file `mybuild.h` together with other changes.
- If you add any new H/C/C++ file, always add it into `urob` file, not only into `Makefile`.

