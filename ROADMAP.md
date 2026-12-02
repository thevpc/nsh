# NSH Roadmap

## Status

The core of milestones 0-5 is implemented and covered by tests:

- functions, `local`, `return`, braced groups
- `if`/`while`/`until`/`for`/`case`/`break`/`continue`
- background jobs, `jobs`, `wait`, `fg`, `bg`, `disown`, `kill %n`, `$!`
- here-documents, `2>&1`-style and generic `n>&m` fd redirection,
  left-to-right redirection order, `exec 3>file`
- `read`, `shift`, `eval`, `exec`, `getopts`, `trap ... EXIT`,
  `set -e/-u/-x/-o pipefail`, integer `$(( ))` with variable resolution
- indexed and associative arrays, array slices, append, element unset,
  quoted `"${a[@]}"`
- parameter expansion including `${!var}`, `${!prefix*}`, defaults,
  trimming, replacement, substring
- `printf`, `export`, `declare`, `typeset`, `readonly`, `let`,
  `mapfile`/`readarray`, `type -a/-t/-p`, `command -v/-V`, `kill -l`
- ANSI-C quoting `$'...'`, locale quoting `$"..."`
- input process substitution `<(cmd)` and output process substitution `>(cmd)`
  (redirection targets stream concurrently through an in-memory pipe;
  plain-argument uses a temp file and runs the consumer afterward)
- recursive `**` pathname expansion with `set -o globstar`
- arithmetic `++`, `--`, bitwise/shift operators, assignment expressions,
  ternary, `(( ... ))`, `let`

- `read` options: `-r`, `-n`, `-N`, `-d`, `-p`, `-a`, `-s`, `-u`
- `wait -n`
- glob options: `nullglob`, `failglob`, `dotglob`, `extglob` for `case` and
  `[[ ]]` patterns, `globstar` option
- shell-level traps: `EXIT`, `ERR`, `DEBUG`, `RETURN`
- `getopts` leading-colon and `OPTERR` handling

Deliberately still limited:

- OS signals are not delivered to traps; only shell-level `EXIT/ERR/DEBUG/RETURN`
- `bg` cannot resume a stopped process (there is no OS stop/continue)
- `exec` cannot replace the JVM; it runs the command and exits the shell
- output process substitution streams only when used as a redirection target;
  when passed as a plain argument it uses a temp file and runs the consumer
  after the producing command
- `[[ ]]` now covers quoted-pattern literals, the full unary file/test
  operator set, and `-a`/`-o` logical forms; rare Bash regex/quoting
  corners may still differ
- extglob patterns support nested alternation and are usable in `case`,
  `[[ == ]]`, and globstar expansion
- `set -e` semantics are still simplified (errExit handling is basic);
  `set -u` terminates a non-interactive shell
- job control has no process groups, Ctrl-C propagation, prompt notifications,
  or real stop/continue
- remaining Bash regex/quoting corners in `[[ ]]`

This document tracks the remaining shell-language work after the pipeline and
redirection fixes. The target is a useful Bash/POSIX-compatible subset while
keeping Nuts integration for external commands.


## Current state

### Already working

- pipes, `|&`, `&&`, `||`, `&`, suffix `&`, `!`, `( ... )`, `{ ...; }`
- all common redirections, here-documents, generic `n>&m`, `exec 3>file`
- functions, `local`, `return`, `if`, `while`, `until`, `for`, `case`,
  `break`, `continue`, `;&` / `;;&`
- jobs, `jobs`, `wait`, `fg`, `bg`, `disown`, `kill %n`, `$!`
- `read`, `shift`, `eval`, `exec`, `getopts`, `trap EXIT`
- `set -e/-u/-x/-o pipefail`, indexed arrays, `[[ ... ]]`,
  integer arithmetic with variables
- external commands in pipelines and redirections

### Missing / incomplete

- `printf`, `export`, `declare`, `typeset`, `readonly`, `let`, `mapfile`
- Parameter expansion operators: `${x:-default}`, `${x:=...}`,
  `${x:+...}`, `${x:?}`, `${x#prefix}`, `${x%suffix}`, `${x/pat/rep}`,
  `${x:offset:length}`, `${!var}`, `${!prefix*}`
- Quoted multi-word `${a[@]}` expansion, array slices, associative arrays,
  `a+=(...)`, `unset 'a[1]'`
- `[[ ]]`: `-nt`, `-ot`, `-ef`, `-o`, `BASH_REMATCH`, and full regex
  quoting/capture semantics
- ANSI-C quoting `$'...'`, locale quoting `$"..."`, process substitution
  `<(cmd)` / `>(cmd)`, arithmetic command `(( ... ))`
- Arithmetic `++`, `--`, bitwise/shift operators, assignments,
  ternary, and `let`
- `exit` with no argument should use the last command status
- `set -e`/`set -u` semantics are simplified; `trap ERR/DEBUG/RETURN`
  and real signal traps are not delivered
- Job control is in-process: no process groups, Ctrl-C propagation,
  job notifications before the prompt, `wait -n`, or real `bg`/`fg`
  stop-continue
- Parser hygiene: the old unused `readNode*` / `readCommand*` grammar
  is still present
- Glob options such as `extglob`, `globstar`, `nullglob`, `failglob`
- `read` options beyond `-r`, `getopts` edge cases, `type -a/-t/-p`,
  `command -v/-V`, `kill -l`

## Milestone 0 - Parser hygiene

Goal: make the active grammar the only grammar and remove duplicate paths.

Tasks:

1. Delete or quarantine `readNodeL0..L5`, `readCommandL1..L3`,
   `readNodeL1..L5` and their node classes if no code uses them.
2. Add word-boundary-aware keyword tokenization. Today `iffy` can tokenize as
   `if` + `fy`; keywords must match a complete word.
3. Add keyword tokens: `then`, `do`, `done`, `fi`, `elif`, `else`, `until`,
   `for`, `in`, `case`, `esac`, `function`.
4. Add parser tests for tokenization and precedence.

Exit criteria:

- No `not yet implemented` node `eval()` remains in the active grammar.
- Keywords are covered by unit tests.

## Milestone 1 - Functions and braced groups

Goal: Bash-compatible function definitions and invocation.

### Syntax

```sh
name() { body; }
function name { body; }
function name() { body; }
```

### Parser

- Add `NshFunctionDefNode` with:
  - function name
  - body `NshCommandNode`
  - original definition text for `type`/`set`
- Detect a definition when the command position starts with:
  - `WORD ( )` (optional whitespace between the name and `(`), or
  - `function WORD [()]`
- Parse the body with a new `readBraceBlock()` that stops at the matching `}`.
- A braced group `{ list; }` is itself an executable node.

### Runtime

- Implement `ScriptNshFunction implements NshFunction`.
- The function manager must be shared by the shell and all child contexts.
- Invocation precedence after alias expansion:
  1. function
  2. builtin
  3. external command
- Function invocation creates a child context:
  - `$0` = function name
  - `$1..$n` = function arguments
  - `$#`, `$@`, `$*` work as usual
- Add `return [n]` with a dedicated `NshReturnException`; `Nsh.evalNode` must
  rethrow it like `NshQuitException`, and the function boundary catches it.
- Add `local name[=value]`:
  - Save the previous value on first `local` in a function frame.
  - Restore all saved values when the function returns.
  - `local` outside a function is an error.
- Update `type`, `command -v`, `set`, and `unset -f`.
- Fix `unset VAR` so it removes variables; keep `unset -f` for functions.

### Tests

- Define/call a function.
- Arguments, `$#`, `$@`, `$?`.
- `return 7`, `return` after a failed command.
- `local` shadows and restores a global.
- Recursive function.
- Function overriding a builtin, and `command name` bypassing it.
- `unset -f`.
- Function defined in a sourced file is visible afterwards.

## Milestone 2 - Job control

Goal: `&` creates a tracked job instead of an untracked daemon thread.

### Model

Create `net.thevpc.nsh.jobs`:

- `NshJob`
  - id (`%1`, `[1]`)
  - command text
  - thread
  - optional `Process` handle for external commands
  - state: `RUNNING`, `DONE`, `FAILED`, `STOPPED`
  - exit code, start/end time
- `NshJobManager`
  - `start(node, context)`
  - `list()`
  - `find("%1")`, `last()`
  - `wait(job)`, `waitAll()`
  - `notifyCompleted()`
  - `disown(job)`

The manager is shell-global and reachable from `Nsh`/`NshContext`.

### Runtime

- `evalInBackground` registers the job with the manager.
- `$!` returns the id of the most recent background job.
- Background stdin defaults to `/dev/null` unless the command redirected it.
- stdout/stderr keep using the shell terminal.
- External executor registers its `Process` with the job so it can be killed.
- Interactive loop prints completed jobs before the prompt.

### Builtins

- `jobs [-l]`
- `wait [job...]`; returns the last waited status
- `fg [job]` (at minimum: wait for it and return its status)
- `bg [job]` (no-op if OS-level stop/continue is not available)
- `disown [job]`
- Extend `kill` to accept `%n` job specs

### Tests

- `sleep 1 & jobs` shows a running job.
- `wait` returns after the job and propagates its exit code.
- `$!` refers to the last job.
- `kill %1` terminates an external `sleep`.
- Background command with redirection does not steal terminal input.
- `jobs` reports completion.

## Milestone 3 - Control flow

Goal: script control flow using the parser nodes that already exist in part.

### Syntax

```sh
if list; then list; [elif list; then list;] [else list;] fi
while list; do list; done
until list; do list; done
for name [in words]; do list; done
case word in pattern) list;; ... esac
break [n]
continue [n]
```

### Implementation

- Reuse/rewrite the existing dead `IfCommand`, `WhileCommand`, `CondBloc`.
- Add `ForCommand`, `CaseCommand`, `BreakCommand`, `ContinueCommand`.
- Add `NshBreakException` / `NshContinueException` (with loop depth) and catch
  them at loop boundaries; `Nsh.evalNode` rethrows them.
- `break`/`continue` outside a loop are errors.
- Implement glob matching for `case` patterns.

### Tests

- `if`/`elif`/`else`, including failure status handling.
- `while` and `until` with a counter.
- `for x in a b c`.
- `case` with `*`, `?`, `[a-z]`, and `;;`.
- Nested loops and `break 2` / `continue 2`.

## Milestone 4 - Here-documents and fd redirection

### Here-documents

- `<<EOF`, `<<-EOF`, quoted delimiters (`<<'EOF'`, `<<"EOF"`).
- Parser holds a pending-heredoc queue. When a `NEWLINE` terminates the current
  logical line, read body lines from `StrReader` until the delimiter and attach
  them to the redirect node.
- Unquoted delimiters perform variable/command expansion; quoted delimiters do
  not.
- `<<-` strips leading tabs.

### File descriptors

- Introduce `NshStdio` in the context: a map of fd 0/1/2 to streams, with the
  existing `in()`/`out()`/`err()` as convenience accessors.
- Apply redirections to the fd table instead of only swapping `out`/`err`.
- Support:
  - `2>&1`, `1>&2`, `n>&m`
  - `n>&-`, `n<&-`
  - `>&file`, `<&file`
  - `<>file`
  - `>|file` (noclobber override)
- Keep the existing `NshPipe` pipeline semantics.

### Tests

- Heredoc with and without expansion.
- `cat <<EOF | grep x`.
- `cmd 2>&1 | cat`.
- `cmd 2>&1 >file` ordering.
- Closing fd and writing to it fails.

## Milestone 5 - Scripting builtins and options

Add the remaining commands scripts commonly need:

- `read [-r] [name...]`
- `shift [n]`
- `eval [args...]`
- `exec [cmd...]`
- `trap ...`
- `getopts`
- `set -e`, `set -u`, `set -o pipefail`
- Arithmetic expansion `$(( ... ))` and `(( ... ))`
- `source`/`.` already exists; verify functions/variables/`return` behavior

Each option should have a small parser/evaluator test and a shell-script
integration test.

## Recommended order

1. Milestone 0 (small, unblocks everything)
2. Milestone 1 (functions + braces)
3. Milestone 2 (job control)
4. Milestone 3 (control flow)
5. Milestone 4 (heredocs + fd)
6. Milestone 5 (scripting builtins)

Milestones 1 and 3 both touch the parser; doing 0 and 1 first avoids merge
conflicts. Job control is mostly independent, so it can be done after 1.

## Risks

- **Two grammars**: the dead `readNode*`/`readCommand*` code can drift. Remove
  it before adding complex syntax.
- **Variable scoping**: `local` is easiest with a per-function save/restore
  frame; a real parent-chain variable model is cleaner but touches `set`,
  `export`, and sourced files.
- **Thread/terminal ownership**: background jobs must not concurrently read the
  interactive terminal. Default background stdin to `/dev/null`.
- **Job termination**: builtins cannot be reliably killed with `Thread.stop`.
  Use a cooperative cancellation flag and document the limitation; external
  processes can be destroyed through their `Process` handle.
