<div align="center">

<img src="nsh-lib/src/main/resources/net/thevpc/nsh/nsh.png" width="112" alt="nsh logo" />

# nsh

**A portable, Bash-compatible shell for the JVM.**

Run Bash-style scripts and interactive sessions on Linux, macOS, and Windows —
or embed a real shell in any Java application.

[![Maven Central](https://img.shields.io/maven-central/v/net.thevpc.nsh/nsh?label=Maven%20Central)](https://central.sonatype.com/artifact/net.thevpc.nsh/nsh)
[![License: LGPL-3.0](https://img.shields.io/badge/license-LGPL--3.0-blue.svg)](https://www.gnu.org/licenses/lgpl-3.0.html)
[![Java 8+](https://img.shields.io/badge/Java-8%2B-orange.svg)](https://github.com/thevpc/nsh)

[Quick start](#quick-start) · [Features](#features) · [Embedding](#embed-nsh-in-java) · [Build](#building-from-source) · [Roadmap](ROADMAP.md)

</div>

---

## Why nsh?

Bash is the lingua franca of build scripts, CI pipelines, and developer tooling — until you need it on Windows, inside a Java process, or on a machine where installing a native shell is not an option. **nsh** closes that gap with a Bash-compatible shell written entirely in Java.

- **Runs anywhere the JVM runs.** Linux, macOS, and Windows with the same syntax and the same builtins.
- **No native dependencies.** No WSL, Cygwin, MSYS2, or platform-specific shell binaries.
- **Bash-compatible by design.** Functions, arrays, arithmetic, conditionals, pipelines, redirections, heredocs, and job control.
- **Embeddable.** Add a scriptable shell to a Java application with a few lines of code.
- **Nuts-native.** Install, update, and run it as a regular Nuts application.

Use nsh for cross-platform build scripts, CI steps, installers, developer tooling, and JVM applications that need shell-style automation.

| | |
|---|---|
| **Runtime** | Java 8 or newer |
| **Platforms** | Linux, macOS, Windows (any JVM) |
| **CLI artifact** | `net.thevpc.nsh:nsh` |
| **Engine artifact** | `net.thevpc.nsh:nsh-lib` |
| **License** | LGPL-3.0 |

---

## Quick start

nsh is distributed as a [Nuts](https://thevpc.github.io/nuts/download.html) application.

Nuts installs it on demand, or you can install it explicitly:

```bash
# Install (optional; Nuts can also run it on demand)
nuts install nsh

# Start an interactive shell
nuts nsh

# Or run a single command
nuts nsh -c 'echo "Hello from nsh $((40 + 2))"'
```

If your Nuts installation exposes the `nsh` companion launcher on `PATH`, you can start it directly:

```console
$ nsh
nsh> echo "Hello, $((6 * 7))"
Hello, 42
nsh> lang=java; echo "I write $lang"
I write java
nsh> for i in 1 2 3; do echo "task $i"; done
task 1
task 2
task 3
```

---

## Usage

### Run a script

Create `deploy.nsh`:

```bash
#!/usr/bin/env nsh

set -e

deploy() {
    local target=${1:-staging}
    echo "Deploying to $target"
    for jar in build/*.jar; do
        cp "$jar" "/srv/app/$target/"
    done
}

deploy "$@"
```

Then run it with arguments:

```bash
nuts nsh deploy.nsh production
```

Scripts with a `.nsh` or `.sh` extension are detected automatically, and `#!/bin/sh`, `#!/bin/bash`, and `#!/bin/nsh` shebangs are recognized. The `#!/usr/bin/env nsh` shebang used above works when the `nsh` launcher is on your `PATH`; otherwise invoke the script through `nuts nsh`.

### Command-line options

| Option | Description |
|---|---|
| `-c <command>` | Execute a command string and exit |
| `-i` | Force interactive mode |
| `-s` | Read commands from standard input |
| `-l`, `--login` | Login shell; loads profile files |
| `--posix` | POSIX compatibility mode |
| `--bash` | Bash compatibility mode |
| `-x` | Print commands before execution (xtrace) |
| `-v`, `--verbose` | Verbose mode |
| `-r`, `--restricted` | Restricted shell |
| `--norc`, `--noprofile` | Skip startup files |
| `--rcfile <file>` | Use an alternate startup file |
| `-?`, `--help`, `--version` | Show help or version information |

### Everyday examples

The examples below assume `nsh` is on your `PATH`; if you run nsh through Nuts, prefix them with `nuts` (for example, `nuts nsh -c '...'`).

| Task | Command |
|---|---|
| Filter a log file | `nsh -c 'cat app.log \| grep -i error \| tail -n 20'` |
| Count entries | `nsh -c 'ls \| wc -l'` |
| Run in the background | `nsh -c 'tar -cf backup.tar . & jobs'` |
| Redirect output | `nsh -c 'grep WARN app.log > warnings.log'` |
| Evaluate arithmetic | `nsh -c 'echo $((2 * 3 + 4))'` |
| Use an indexed array | `nsh -c 'a=(one two three); echo "${a[1]} of ${#a[@]}"'` |
| Test a file | `nsh -c '[[ -f pom.xml ]] && echo present'` |
| Chain built-in commands | `nsh -c 'cat pom.xml \| grep artifactId \| head -n 3'` |

---

## Features

### Shell language

- Pipelines and lists: `|`, `|&`, `&&`, `||`, `;`, `&`, subshells `( ... )`, and brace groups `{ ...; }`
- Redirections: `>`, `>>`, `<`, `2>&1`, `&>`, `n>&m`, `exec 3>file`, heredocs (`<<`, `<<-`), and input process substitution `<(cmd)`
- Control flow: `if`/`elif`/`else`, `while`, `until`, `for`, `case` (including `;&` and `;;&`), `break`, and `continue`
- Functions: `name() { ...; }`, `function name`, positional arguments, `local`, `return`, and recursion
- Variables: assignment, `export`, `readonly`, `declare`/`typeset`, and parameter expansion (defaults, trimming, replacement, slices, indirection)
- Indexed arrays: element assignment, appends, slices, `${#a[@]}`, and quoted `"${a[@]}"`
- Arithmetic: `$(( ... ))`, `(( ... ))`, and `let`, with integer operators, assignments, `++`/`--`, and the ternary operator
- Conditions: `[ ... ]`, `[[ ... ]]`, regex matching with `=~` and `BASH_REMATCH`, file tests, and `-nt`/`-ot`/`-ef`
- Quoting: single and double quotes, ANSI-C `$'...'`, locale `$"..."`, and escape sequences

### Builtins and commands

More than 70 builtins, including:

- **Shell builtins:** `alias`, `bg`, `break`, `cd`, `command`, `continue`, `declare`, `disown`, `echo`, `eval`, `exec`, `exit`, `export`, `false`, `fg`, `getopts`, `help`, `history`, `jobs`, `let`, `local`, `printf`, `pwd`, `read`, `readonly`, `return`, `set`, `shift`, `source`, `test`, `trap`, `true`, `type`, `typeset`, `unalias`, `unset`, `version`, and `wait`
- **Common utilities:** `basename`, `cat`, `chmod`, `clear`, `cp`, `date`, `df`, `dirname`, `grep`, `head`, `hosts`, `jps`, `kill`, `ls`, `mkdir`, `mv`, `ps`, `rm`, `ssh`, `tail`, `tar`, `touch`, `uname`, `wc`, `wget`, `whoami`, `zip`, and `unzip`
- **Nuts helpers:** `json`, `xml`, `props`, `login`, `logout`, and `autocomplete`

### Runtime

- Interactive command history and tab completion
- Login/logout profiles compatible with Bash conventions
- Job tracking with `jobs`, `wait`, `fg`, `bg`, `disown`, and `kill %n`
- Embeddable engine for Java applications
- Full Nuts application lifecycle: install, update, and uninstall

---

## Compatibility

nsh targets a practical Bash/POSIX subset rather than byte-for-byte Bash emulation. The core language and everyday tooling are in place; the remaining work is tracked in [ROADMAP.md](ROADMAP.md).

**Known limitations**

- Job control is in-process: `jobs`, `wait`, `fg`, `bg`, `disown`, and `kill %n` work for tracked jobs, but there are no OS process groups, Ctrl-C propagation, or true stop/continue.
- `trap ... EXIT` is honored. Other signal names are accepted but are not delivered by the JVM.
- `exec` runs the command and then exits the shell; it cannot replace the JVM process.
- Associative arrays, output process substitution `>(cmd)`, and glob options such as `extglob`, `globstar`, `nullglob`, and `failglob` are not implemented yet.
- Some Bash regex and `set -e`/`set -u` corner cases are simplified.

---

## Embed nsh in Java

`nsh-lib` is the standalone shell engine. Add it to your project:

```xml
<dependency>
    <groupId>net.thevpc.nsh</groupId>
    <artifactId>nsh-lib</artifactId>
    <version>1.2.0.0</version>
</dependency>
```

Replace `1.2.0.0` with the latest version published on Maven Central.

Then run a script:

```java
import net.thevpc.nsh.Nsh;
import net.thevpc.nsh.NshConfig;

public class EmbeddedShell {
    public static void main(String[] args) {
        Nsh sh = new Nsh(new NshConfig()
                .setIncludeDefaultBuiltins(true)
                .setIncludeExternalExecutor(true));

        String script =
                "greet() {\n" +
                "  echo \"Hello, $1!\"\n" +
                "}\n" +
                "greet world\n";

        int status = sh.executeScript(script, sh.getRootContext());
        System.exit(status);
    }
}
```

`NshConfig` lets you control which builtins are loaded and plug in history, completion, error handling, and external command execution for your own shell.

---

## Project layout

| Path | Description |
|---|---|
| `nsh-lib/` | Shell engine: parser, AST, evaluator, builtins, jobs, history, and completion |
| `nsh/` | Nuts application entry point and CLI integration |

The engine and the command-line application are separate artifacts, so `nsh-lib` can be embedded without pulling in the Nuts application wrapper.

---

## Building from source

**Requirements:** JDK 8 or newer and Maven 3.6+.

```bash
git clone https://github.com/thevpc/nsh.git
cd nsh
mvn clean install
```

The build produces the `nsh-lib` engine and the `nsh` application. Run the test suite with:

```bash
mvn test
```

The tests cover the shell language, pipelines, redirections, expansion, job control, and built-in commands.

---

## Documentation

- [nsh in the Nuts application catalog](https://thevpc.github.io/nuts/apps.html#app-nsh)
- [Nuts documentation](https://thevpc.github.io/nuts/versions/v1.2.0/doc-nuts.html)
- [CHANGES.md](CHANGES.md) — recent language and command additions
- [ROADMAP.md](ROADMAP.md) — compatibility work and known gaps

---

## Contributing

Contributions are welcome. Open an [issue](https://github.com/thevpc/nsh/issues) to report a bug or propose a feature, or submit a pull request with tests for new shell behavior.

---

## License

nsh is released under the [GNU Lesser General Public License v3](https://www.gnu.org/licenses/lgpl-3.0.html).
