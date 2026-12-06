# NSH Command Additions

## Shell language additions

### Functions

- `name() { ... }`, `function name { ... }` and `function name() { ... }`.
- Function arguments (`$1`, `$#`, `$@`, ...), `$0` = function name.
- `return [n]`, `local name[=value]`.
- Functions take precedence over builtins; `command name` bypasses functions.
- `type name` reports functions.
- `unset name` removes variables, `unset -f name` removes functions.

### Control flow

- Braced groups `{ ...; }`.
- `if` / `elif` / `else` / `fi`.
- `while` / `until` / `do` / `done`.
- `for name [in words]; do ...; done`.
- `case word in pattern) ...;; esac` with glob patterns.
- `break [n]`, `continue [n]`.
- Keyword tokenization is now word-boundary aware.

### Job control

- `cmd &` and `cmd & other` create tracked background jobs.
- `jobs [-l]`, `wait [job...]`, `fg [job]`, `bg [job]`, `disown [job...]`.
- `kill %n` for jobs, `$!` for the last background job id.
- Background jobs get `/dev/null` as stdin so they do not steal terminal input.

### Redirections and script input

- Here-documents: `<<EOF`, `<<-EOF`, quoted delimiters.
- `2>&1`, `1>&2`, `2>&-`, `1>&-`, `>&1`, `>&2`, and generic `n>&m` /
  `n<&m` / `n>&-` descriptors.
- Generic fd-prefixed output/input: `3>file`, `3>>file`, `3<file`, plus
  `exec 3>file`.
- Redirections are now applied left-to-right, so `>file 2>&1` and
  `2>&1 >file` behave like Bash.
- Redirection does not create a subshell: variables set by a redirected
  command (for example `read x < file`) persist.

### Arrays and expressions

- Indexed arrays: `a=(one two)`, `a[1]=value`, `${a[0]}`, `${a[@]}`,
  `${#a[@]}`.
- `[[ ... ]]`: string equality/ordering, regex `=~`, numeric tests,
  unary file tests, `&&`, `||`, `!`.
- `case` fallthrough: `;&` and `;;&`.
- Arithmetic `$(( ))` now resolves variable names and `$var`.

### Scripting builtins and options

- `read [-r] [-n N] [-N N] [-d delim] [-p prompt] [-a array] [name...]`
- `shift [n]`, `eval ...`, `exec ...`
- `set -- args...`, `set -e/+e`, `set -u/+u`, `set -x/+x`,
  `set -o pipefail/nullglob/failglob/dotglob/extglob/globstar`
- `set -u` terminates a non-interactive shell on an unbound variable
- `getopts` now handles leading-colon silent mode and `OPTERR`
- `extglob` patterns are supported in `case` and `[[ ]]` (`@(...)`,
  `+(...)`, `?(...)`, `*(...)`, `!(...)`)
- `trap ... EXIT/ERR/DEBUG/RETURN` (OS signals are stored but not delivered)
- `getopts optstring name [args...]`
- `printf`, `export`, `declare`, `typeset`, `readonly`, `let`,
  `mapfile`/`readarray`, `kill -l`, `type -a/-t/-p`, `command -v/-V`
- `exit` with no argument now uses the last command status
- `wait -n`
- Arithmetic expansion `$(( ... ))` for integers, `+ - * / %`,
  comparisons, `&&`, `||`, `!`, parentheses, bitwise/shift operators,
  assignments, `++`/`--`, ternary, and variable names.
- Arithmetic command `(( ... ))`.

### Parameter expansion and arrays

- `${x:-default}`, `${x:=...}`, `${x:+...}`, `${x:?...}`
- `${x#pat}`, `${x##pat}`, `${x%pat}`, `${x%%pat}`
- `${x/pat/rep}`, `${x//pat/rep}`
- `${x:offset:length}`, `${!var}`
- `${a[@]}`, `${a[*]}`, `${#a[@]}`, quoted `"${a[@]}"`, slices
- `a=(...)`, `a+=(...)`, `a[n]=v`, `unset 'a[n]'`
- associative arrays: `declare -A m`, `m[key]=v`, `${m[key]}`,
  `${!m[@]}`, `${#m[@]}`, `unset 'm[key]'`
- `${!prefix*}` variable-prefix expansion

### Expressions and quoting

- `[[ ... ]]`: `==`, `!=`, `=~` with `BASH_REMATCH`, quoted-pattern
  literal semantics, mixed quoting in `=~`, string ordering, the full
  unary file/test set, `-nt/-ot/-ef`, `-o`, `-a`/`-o` logical forms,
  numeric tests, `&&`, `||`, `!`
- quoted extglob syntax is treated literally in `==` / `!=`
- extglob path matching inside `globstar` is segment-aware
- `case` fallthrough `;&` and continue matching `;;&`
- ANSI-C quoting `$'...'`, locale quoting `$"..."`
- input and output process substitution: `<(cmd)` and `>(cmd)`
  (output streams concurrently through an in-memory pipe when used as a
  redirection target; plain arguments use a temp file and run afterward)
- recursive `**` pathname expansion with `set -o globstar`

## Pipeline and Redirection Fixes

### Parser

- Implemented the previously unimplemented `BinOp`, `UnOpSuffix` and `UnOpPrefix`
  AST nodes used by the active grammar, so `|`, `&&`, `||`, `&` and redirections
  actually execute instead of throwing `not yet implemented`.
- Fixed operator precedence: redirections bind tighter than `|`, which binds
  tighter than `&&`/`||`, which bind tighter than `;`/newlines.
- Redirection tokens (`>`, `>>`, `<`, `&>`, `&>>`, `2>`, `2>>`, ...) are now
  command separators instead of being passed as literal arguments.
- Added `$?`, `$#`, `$$`, `$!`, `$*`, `$@` and standalone `!` tokenization.
- Parentheses no longer leak a trailing `)` into the command arguments.

### Evaluation

- Replaced the `PipedInputStream`/`PipedOutputStream` based pipeline with a
  bounded, thread-safe in-memory `NshPipe`. This removes the intermittent
  `Write end dead` / `Pipe closed` failures and supports writes larger than
  the pipe buffer.
- Pipeline producer output is flushed and closed before EOF is signalled, and
  the read side is closed when the consumer exits early so producers cannot
  deadlock.
- Pipeline exit status is now the status of the last command.
- Implemented `>`, `>>`, `<`, `&>`, `&>>`, `2>` and `2>>` redirections.
- `false; echo ok` now continues after the failing command (unless `set -e`).
- Child contexts get their own copied session, so redirecting a pipeline stage
  no longer replaces the shell's terminal streams.

### External Commands

- External commands are executed with a plain `ProcessBuilder` and their
  stdin/stdout/stderr are wired to the shell context. External commands can
  now participate in pipelines and redirections.
- External exit codes are propagated instead of always returning `0`.
- Binary executables are no longer mistaken for scripts (reading their first
  line used to throw `MalformedInputException`).

### Commands

- `cat`, `grep`, `head` and `tail` now read from standard input, so they can be
  used on the right hand side of a pipe.
- `head`/`tail` default to 10 lines and support `-n N` and `-N`.
- `echo -e` now actually applies escape processing.

## Summary

Added three essential POSIX commands to NSH (Nuts Shell) to improve shell compatibility and reduce dependency on external system commands.

## Commands Implemented

### 1. `wc` - Word Count

- **File**: `nsh-lib/src/main/java/net/thevpc/nsh/cmd/impl/posix/WcCommand.java`
- **Options**: `-l` (lines), `-w` (words), `-c` (bytes), `-m` (chars), `-L` (max line length)
- **Features**: Multiple file support, stdin input, totals calculation

### 2. `touch` - File Creation & Timestamp Update

- **File**: `nsh-lib/src/main/java/net/thevpc/nsh/cmd/impl/posix/TouchCommand.java`
- **Options**: `-a` (access time), `-m` (modification time), `-c` (no-create)
- **Features**: Creates empty files, updates timestamps, multiple file support

### 3. `mv` - Move/Rename Files

- **File**: `nsh-lib/src/main/java/net/thevpc/nsh/cmd/impl/posix/MvCommand.java`
- **Options**: `-f` (force), `-i` (interactive), `-n` (no-clobber), `-v` (verbose)
- **Features**: Rename files, move to directories, multiple source files

## Files Modified

- `nsh-lib/src/main/resources/META-INF/services/net.thevpc.nsh.cmd.NshBuiltin` - Added command registrations

## Testing

All commands tested and verified working:

```bash
wc pom.xml           # ✓ 241 lines, 264 words, 10473 bytes
wc -l pom.xml        # ✓ 241 lines
touch /tmp/test.txt  # ✓ File created
mv test.txt renamed  # ✓ File renamed
```

## Impact

- Improved POSIX compliance
- Enhanced portability across systems
- Reduced reliance on external commands
- Better bash script compatibility
