# WOLF Mini SIT

工作区为 Sauron 根目录的 __sit__。在 Saurons/tools/sit 维护启动器源码，运行 bootstrap.ps1 更新脚本和入口。配置、保护值、运行镜像与数据只在本机，启动器不会初始化数据库或更新镜像。

首次重建依赖时，可执行 `bootstrap.ps1 -LacertaWheel <本地构建的 whl 文件>`。版本号本身不能说明兼容性，脚本检查 scenario 和 terminal delivery 两项能力。运行时使用本机既有的 Python 3.14、Serpent 开发依赖和 SIT 独立安装的 Lacerta。不要在运行中升级虚拟环境。

从 Sauron 根目录重建时，Lacerta 源码在 `../../Pinecone/pinecone-lacerta`。取该工程的 `src`、`pyproject.toml`、`README.md`、`LICENSE` 到独立临时目录，用 `odin-serpent-engine/.venv/win/Scripts/python.exe -B -m build --wheel --no-isolation <临时目录>` 构建。取临时目录下的 `dist/*.whl`，安装并验证后清理该临时目录。

独立 Shuttle 启动类源码在 `Saurons/tools/sit/shuttle/SitShuttle.java`。用 JDK 11 的 `javac -parameters -encoding UTF-8 -proc:none -cp "__sit__/runtime/shuttle/classes;__sit__/runtime/shuttle/libs/*" -d <独立输出目录> Saurons/tools/sit/shuttle/SitShuttle.java` 编译。核对输出的 `sit/SitShuttle.class` 和 `sit/SitShuttle$1.class`。该命令仅重建启动类，不更新运行目录。

- Status.cmd 查进程、监听、路由、远端和队列。Doctor.cmd 额外检查配置和在途工作。
- Start-All.cmd 按依赖补启，Stop-All.cmd 反序停机，Restart-All.cmd 先检查再重启。操作前停止手工提交任务；存在周期调度或在途工作会拒绝停机。
- GC.cmd 默认预览；GC.cmd --apply 清理过期滚动日志和有结束标记的测试、构建工作区。不清理数据库、卷、业务制品或未登记目录。
- 无人值守调用先设置当前会话 SIT_NO_PAUSE=1，或使用 .\launcher\manage.ps1 -Action Status 等入口。
- --service 可选 mysql、titan、shuttle、shadow、hercules、master、edge、sentinel、processor、shadow-fe、titan-fe。Start 自动补依赖，Stop 遇到仍依赖它的进程会拒绝。--profile 可用 foundation、storage、platform、compute、full。
- Lizard 仅管理 hercules-v2-sit 和 hercules-sentinel-lab 两个用户级临时单元，使用现有 SSH 配置。共享 Spark、HMS、正式运行项不在清单中。
- 运行包固定在 runtime；Java 工作目录为 config 下各服务目录；前端和 Serpent 按开发模式引用源工程。MySQL 位于 data/mysql/primary，Titan 外挂仅开放指定数据子目录。日志按每流 64 MiB 滚动，保留两段。诊断看 logs/服务名，SIT 保留 SQL DEBUG。
- 专项临时目录采用 tests/领域/场景/运行号 或 temp/类型/运行号；创建者负责立即析构。仅无进程、无挂载、无数据库依赖的纯临时目录允许最后写入 .reclaimable 空文件，交给 GC 兜底。未确认归属的残留手工核实。

常用命令：

```powershell
.\launcher\manage.ps1 -Action Status
.\launcher\manage.ps1 -Action Start -Profile Storage
.\launcher\manage.ps1 -Action Restart -Service edge
.\launcher\manage.ps1 -Action GC
.\launcher\manage.ps1 -Action GC -Apply
```

本机端口：MySQL 13371；Shadow 11183 / 15477 / 15888；Titan 15480 / 15481 / 15482；独立 Shuttle 25477；Hercules 16799 / 15898；Serpent 16783 / 16784；开发前端 9335 / 19335。启动入口为两套前端显式传入 SIT 代理地址。裸跑旧工程的开发命令不受此入口管理。

STOPPED 代表未运行；UNMANAGED、CONFLICT 或 UNKNOWN 需要先核对本机进程或远端单元。启动器拒绝按端口接管。应用正常停机顺序由依赖决定；Windows 应用在排空后终止进程，MySQL 通过 SQL SHUTDOWN 退出。状态检查与手动提交之间没有事务锁，请在停机期间暂停提交。
