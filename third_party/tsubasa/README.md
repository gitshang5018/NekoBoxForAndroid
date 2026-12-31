# tsubasa / yamabiko 内置核心

APK 内置的 `libtsubasa.so` 是 [yamabiko](https://github.com/AFK-in-RL/yamabiko)
客户端核心（基于 [tsubasa](https://github.com/AFK-in-RL/tsubasa) 协议），
CI 从官方仓库钉住 tag（见 `buildScript/lib/plugins.sh` 的
`YAMABIKO_VERSION`）交叉编译，不在本仓库存放二进制。

许可证：PolyForm Noncommercial License 1.0.0，**仅限非商用**。
Required Notice: Copyright 2026 AFK-in-RL (https://github.com/AFK-in-RL)

- `LICENSE-yamabiko`：yamabiko 的许可证全文
- `LICENSE-tsubasa`：tsubasa 的许可证全文
- `NOTICE`：上游要求的版权声明

本分支其余部分按 GPL-3.0 发布（见仓库根 LICENSE）；tsubasa/yamabiko
核心部分不适用 GPL-3.0，也不得用于商业分发。
