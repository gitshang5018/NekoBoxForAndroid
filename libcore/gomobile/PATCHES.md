# Local patches on gomobile

This directory is a vendored copy of upstream
[MatsuriDayo/gomobile](https://github.com/MatsuriDayo/gomobile) (`master2`
branch, imported in `f6c0a71`), installed as `gomobile-matsuri` /
`gobind-matsuri` by `libcore/init.sh`. When rebasing onto upstream, re-apply
or drop each patch below after checking whether upstream has fixed the issue.

Local patches:

| Commit | Title | Notes |
|---|---|---|
| `5746ece` | gomobile init: skip upstream gobind install when GOBIND is set | `cmd/gomobile/init.go`: `runInit` unconditionally ran `go install golang.org/x/mobile/cmd/gobind@latest`, but this fork's `bind` honors the `GOBIND` env var and `libcore/init.sh` always passes `GOBIND=gobind-matsuri`, so the upstream binary was never used. Upstream x/mobile now requires Go >= 1.26, and with `GOTOOLCHAIN=local` (actions/setup-go v6+) the install became a hard CI failure. The install is skipped when `GOBIND` is already set. Rebase note: keep the `GOBIND` honor logic in `bind` and this guard together; dropping only one half silently reintroduces the useless `@latest` install. |
| upstream `574ceaa` + `1dceadb` | bind: support go/types.Alias / use types.Unalias | Transplanted 2027-01-01 from golang/mobile (Hajime Hoshi, CL 740861/741600, fixes golang/go#70698): bind/{gen,gengo,genjava,genobjc,types}.go Unalias handling, bind/testdata/aliases.* goldens, godebug gotypesalias=0 removed from go.mod (Go 1.27 rejects it). go.mod deps aligned to upstream HEAD (x/tools v0.54.0, x/mod v0.44.0, x/sync v0.25.0, x/image v0.49.0, shiny 20261206, go directive 1.26.0). |
| local | bind: Unalias in typeString default branch | golang/go#71827 residual not fixed upstream: alias to a basic type in an exported interface method (type Mode = string) was emitted unqualified in generated Go. Fixed in bind/gengo.go typeString (default + Named branch) and covered by WithMode in bind/testdata/aliases.go. Drop when upstream fixes #71827. |
