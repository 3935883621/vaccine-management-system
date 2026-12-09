# 疫苗管理系统（Vaccine Management System）

面向居民预约、机构接种作业和生产商供货的 Web 课程设计原型，覆盖生产批次、供货入库、库存、受种者、预约、接种记录及异常处置。支持居民、机构管理员、生产商、超级管理员四类登录角色。

本文于 **2026-12-08** 按当前工作区源码和配置整理。最近一次功能实施记录为 [2026-12-05 实施与验收记录](.dev_docs/temp_doc/09_已批准改进项实施与验收记录.md)。历史文档已归档至 [.dev_docs/outdated/](.dev_docs/outdated/)。

## 功能与入口

| 角色 | 常规页面 | 业务作业中心 |
|---|---|---|
| 居民 | 疫苗与机构查询、班次预约、我的预约、接种记录 | 受种者档案、监护或成人代办关系申请与解除、站内通知 |
| 机构管理员 | 库存预警、护士与班次、供货入库、接种处理 | 单人取消或暂缓、机构内改约、补录与更正申请、库存流水、盘点报损与销毁申请、调拨、供货异常和退回、留观及异常跟进、召回处置 |
| 生产商 | 疫苗资料申请、本厂关联、生产批次、供货记录 | 申请进度、供货异常与退回、召回申请 |
| 超级管理员 | 机构及管理员账号创建、生产商创建、基础资料与疫苗维护 | 业务审核、受种者关系核实、免疫程序版本配置、批次召回 |

各角色菜单均有“业务作业中心”，对应 `/user/workflows`、`/admin/workflows`、`/manufacturer/workflows`、`/super/workflows`。护士是机构维护的业务对象；接种由机构管理员操作并记录实际接种护士。

### 主要业务规则

- **受种者与授权**：登录账号与受种者分离；监护或成人代办关系经超管核实后生效，解除后失去对应访问和操作权限。重复预约、时段冲突和剂次按受种者判断。
- **免疫程序**：超管配置有来源的程序版本、连续剂次、年龄范围和最小间隔；疗程绑定程序版本，新版本不改写已有疗程。默认关闭简化演示剂次，未配置适用程序时不能直接预约。
- **预约与接种**：预约前检查班次、余位、程序和冲突，按 FEFO 选择效期覆盖接种日的库存。班次开始后禁止新预约；正常接种确认限班次时段内，并复核批次、库存和程序条件。
- **取消与收尾**：居民取消截止时间默认距班次开始 24 小时；取消后释放库存和名额并保留历史，可重新预约符合条件的班次。机构可办理单人处置和本机构内原子改约；到期未接种预约自动收尾为爽约。
- **接种事实**：独立保存接种记录、实际护士、实际时间及关键资料快照。补录、更正由机构申请、超管复核；撤销误确认保留审计，不自动增加实物库存。迁移历史标记为 `LEGACY_UNVERIFIED`。
- **供货与库存**：支持分批入库、日期与额度校验、草稿和发运、拒收与退回；实际退回经厂商确认后才回补额度。库存保留期初与变动流水，支持盘点、报损、销毁和机构间调拨。
- **预警与召回**：临期、过期及低库存预警；过期扫描释放关联预约并封锁库存。召回检查覆盖预约、接种、收货和调拨，保留影响清单与处置记录。
- **逐支管理**：具有真实包装码的库存可在本地建档、流转与使用；旧无编码库存继续按批次管理。
- **留观与消息**：接种后记录留观和实际离开、异常事件及跟进；业务事务内生成站内消息，下一剂提醒按业务键去重。

## 技术与目录

| 层次 | 当前实现 |
|---|---|
| 前端 | Vue 3、Vite 8、Element Plus、Vue Router、Pinia、axios |
| 后端 | Java 25、Spring Boot 3.5.16、MyBatis-Plus 3.5.18.1、JdbcTemplate |
| 认证 | jjwt 0.12.6、自定义 JWT/角色拦截器、BCrypt 密码哈希 |
| 数据库 | MySQL 8、InnoDB、utf8mb4；基础表加工作流扩展表、约束、索引及库存审计触发器 |
| 构建与运行 | Maven、npm；Windows PowerShell/CMD 管理脚本 |

基础建表脚本包含 13 张表。当前版本启动后还会创建受种者、接种记录、免疫程序、库存事件、调拨、召回、留观、消息等扩展表，不能将完整数据库描述为只有 13 张表。

```text
vaccine-management-system/
├── backend/
│   ├── src/main/java/com/vaccine/
│   │   ├── controller/、service/、mapper/  # 原有角色业务
│   │   ├── security/                     # 登录认证和权限
│   │   └── workflow/                     # 作业、审核、提醒与升级
│   ├── src/main/resources/
│   │   ├── application.yml               # 数据源、JWT、业务参数
│   │   └── workflow-schema.sql           # 工作流扩展表
│   └── src/test/java/com/vaccine/service/
├── frontend/src/                         # 四角色页面与业务作业中心
├── sql/                                 # 基础初始化、旧升级及展示数据脚本
├── .dev_docs/
│   ├── temp_doc/                        # 最近实施与验收记录
│   ├── 不可修改/                         # 原始答辩要求与报告模板
│   └── outdated/                        # 保留原内容的历史文档
├── server.config.json                   # 端口、工具路径、数据库目标
├── server.ps1、server.cmd                # 服务管理
├── start.cmd、stop.cmd                   # 一键启停入口
└── demo.ps1                             # 改造前演示脚本，见下方说明
```

## 环境与配置

| 软件 | 要求 |
|---|---|
| JDK | 25；项目当前配置为 Temurin |
| Maven | 安装后将 `mvn.cmd` 所在目录加入 `PATH` |
| Node.js | 与项目 Vite 匹配：`^20.19.0` 或 `>=22.12.0`，包含 npm |
| MySQL | 8.x；运行账号需要业务读写和启动升级所需的建表、改表、索引及触发器权限 |

[server.config.json](server.config.json) 维护本机启动配置，换电脑时需要调整 JDK 和 Node 路径。

| 配置 | 当前值或用途 |
|---|---|
| `backend.port` | `4441` |
| `frontend.port` | `4442` |
| `database.host` / `port` / `name` | `localhost` / `3306` / `vaccine_db` |
| `backend.javaHome` | JDK 安装目录 |
| `frontend.nodeHome` | 包含 `node.exe` 和 `npm.cmd` 的目录 |

[application.yml](backend/src/main/resources/application.yml) 维护数据源账号密码、JWT 密钥和 `vaccine.*` 业务配置。服务脚本将端口及数据库目标通过环境变量注入后端；直接执行 Maven 时不会自动读取 `server.config.json`，未覆盖时后端端口为 `8080`。Vite 开发服务读取根目录配置，将 `/api` 代理至后端。

## 首次安装与启动

以下命令从项目根目录执行。先启动 MySQL，再配置数据库凭据和工具路径。

### 1. 初始化一个全新的数据库

用 MySQL 客户端连接，输入密码后执行 SQL。示例 `SOURCE` 路径对应本项目位置，其他目录请替换。

```powershell
mysql --host=localhost --port=3306 --user=root --password --default-character-set=utf8mb4
```

```sql
CREATE DATABASE vaccine_db DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE vaccine_db;
SOURCE C:/Users/admin1/project/vaccine-management-system/sql/01_schema.sql;
SOURCE C:/Users/admin1/project/vaccine-management-system/sql/02_data.sql;
EXIT;
```

`01_schema.sql` 会删除并重建基础表，`02_data.sql` 会清空并写入基础演示数据，**仅用于新库初始化**。不要在已有或已升级的业务库重跑，也不要将“可重复执行”理解为保留数据。

### 2. 安装前端依赖

```powershell
Push-Location frontend
npm install
Pop-Location
```

### 3. 启动并检查

```powershell
.\server.cmd start all
.\server.cmd status
```

后端启动时由 `WorkflowSchema` 自动创建扩展表、补充字段及索引，映射本人档案和历史接种记录，并建立库存期初与审计触发器。空库必须先完成基础初始化；服务脚本不会代为建库或导入演示数据。

- 页面入口：[http://localhost:4442/login](http://localhost:4442/login)
- 后端健康检查：[http://localhost:4441/api/ping](http://localhost:4441/api/ping)
- 前端代理健康检查：[http://localhost:4442/api/ping](http://localhost:4442/api/ping)

升级未完成时健康检查返回未就绪；正常结果包含 `status: "ok"` 和 `service: "vaccine-backend"`。地址来自当前配置，不表示服务始终在线。

### 已有数据库升级

先停止服务并备份目标库，随后用当前代码启动后端，等待自动升级完成并核对日志及健康检查。升级以新增表、字段和索引、历史映射为主，不执行初始化脚本中的删表操作；迁移后的历史信息保留来源标记。

`sql/03_appointment_rebooking.sql` 是早期取消重约专项升级脚本，不能代替当前工作流升级。当前 `WorkflowSchema` 会处理旧预约索引，建立以 `(recipient_id, active_shift_id)` 为基础的唯一约束；完成当前升级后无需再运行该旧脚本。

### 服务管理

```powershell
.\server.cmd start all
.\server.cmd stop all
.\server.cmd restart backend
.\server.cmd restart frontend
.\server.cmd status
.\server.cmd config
```

目标可选 `backend`、`frontend`、`all`，默认 `all`。也可用 `.\server.ps1` 执行相同命令；CMD 中可直接运行 `start.cmd`、`stop.cmd`。修改端口、后端配置或代码后按需重启。启动日志位于 `.logs/backend.log` 和 `.logs/frontend.log`。

## 演示账号与操作顺序

以下账号由 `02_data.sql` 写入，初始密码均为 `123456`；登录时选择对应角色。实际部署中的账号状态以数据库为准。

| 角色 | 基础演示账号 |
|---|---|
| 超级管理员 | `superadmin` |
| 生产商 | `huaxia`、`guokang` |
| 机构管理员 | `inst_admin1`、`inst_admin2` |
| 居民 | `zhangsan`、`lisi`、`wangwu`、`zhaoliu` |

建议按以下顺序体验当前流程：

1. 超管创建机构、机构管理员和生产商；维护或审核发布疫苗资料，并在业务作业中心为疫苗配置已核对的免疫程序。
2. 生产商关联产品，建立生产批次和供货；机构按实际接收量分批入库。
3. 机构维护护士和未来班次；居民确认本人档案，需要代约时先申请并完成关系核实。
4. 居民选择受种者、疫苗、机构和班次预约；在预约列表核对结果。取消须满足配置的截止时间。
5. 机构在班次时段内选择实际护士确认接种；逐支库存需提供对应包装码。随后办理留观与实际离开，居民查看接种记录和站内消息。
6. 在业务作业中心体验改约、补录更正申请、盘点报损、调拨或召回；需要复核的事项由超管办理。

默认 `vaccine.allow-legacy-demonstration=false`。若仅演示简化剂次，可在启动服务的终端中设置 `$env:VACCINE_ALLOW_LEGACY_DEMONSTRATION='true'` 后重启后端，页面会标识演示模式。正常模式应由超管配置有来源的非演示程序；演示规则不能代替实际接种依据。

### 扩充展示数据

`sql/04_showcase_data.sql` 与 `sql/load_showcase.ps1` 提供带 `【演示】`、`SHOW-`、`show_` 标识的附加数据。导入脚本支持 `-ValidateOnly`，以及通过 `-MySql` 指定客户端；会创建并清理隔离验证库，需要相应权限。

如需导入，先停止服务、备份目标库，再执行 `.\sql\load_showcase.ps1`，完成后重新启动后端，使新增居民、预约与历史接种完成工作流映射。脚本以 `show_super` 为整组完成标记，重复执行跳过已导入数据，不刷新班次日期。已升级库中的核对结果需结合当前业务状态判断。

附加账号包括 `show_super`、`show_admin01`～`show_admin06`、`show_factory01`～`show_factory04`、`show_user001`～`show_user180`，初始密码均为 `123456`。预置数据和相对日期仅代表导入时状态；预约仍需满足当前程序、授权、库存与时间条件。

`demo.ps1` 保留的是改造前的接口流程，包含直接创建厂商疫苗、旧注册样例以及时间模拟；尚未适配当前资料审核、身份校验和程序规则，不能作为当前版本的一键验收入口。其 `-Reset` 参数会重置基础数据。

## 业务参数与库存口径

| `vaccine.*` 参数 | 当前默认值 | 含义 |
|---|---|---|
| `near-expiry-days` | `30` | 临期天数 |
| `low-stock-threshold` | `10` | 低库存阈值 |
| `cancel-deadline-hours` | `24` | 居民取消截止小时数 |
| `alert-scan-cron` | `0 0 2 * * *` | 每日 02:00 库存扫描 |
| `no-show-grace-minutes` | `0` | 班次结束后爽约宽限，不延长确认时段 |
| `no-show-scan-ms` | `60000` | 爽约扫描间隔 |
| `observation-minutes` | `30` | 留观时长，可用 `VACCINE_OBSERVATION_MINUTES` 覆盖 |
| `reminder-ms` | `3600000` | 下一剂提醒扫描间隔 |
| `allow-legacy-demonstration` | `false` | 是否允许简化演示程序 |

单条库存的 `quantity` 表示未锁定数量，`locked_quantity` 表示预约锁定数量，两者之和为该库存记录的当前实存；是否可用于预约还受效期、状态和召回等条件限制。班次 `current_count` 表示待接种人数。

| 动作 | 未锁定量 | 锁定量 | 班次待接种人数 |
|---|---:|---:|---:|
| 预约成功 | −1 | +1 | +1 |
| 普通确认接种 | 0 | −1 | −1 |
| 取消或爽约释放 | +1 | −1 | −1 |

补录、退货、调拨、报损、盘点与销毁各自记录实物变化，不能把 `quantity + locked_quantity` 当作永不变化的初始入库量。

## 构建与验证

在已配置 JDK 25、Maven 和 Node.js 的终端中执行：

```powershell
Push-Location backend
mvn test
mvn -DskipTests package
Pop-Location

Push-Location frontend
npm run build
Pop-Location
```

未启用数据库测试时，`MySqlWorkflowTest` 会跳过。运行真实 MySQL 集成与并发测试：

```powershell
Push-Location backend
$env:MYSQL_WORKFLOW_TEST='true'
mvn test
Remove-Item Env:MYSQL_WORKFLOW_TEST
Pop-Location
```

测试创建、重建并清理随机命名的 `vaccine_test_<UUID>` 隔离库，账号需有建库和删库权限。默认连接 `localhost:3306`，凭据取自 `application.yml`；可用 `MYSQL_TEST_SERVER`（以 `/` 结尾的 JDBC 服务地址）、`MYSQL_TEST_USER`、`MYSQL_TEST_PASSWORD` 覆盖。测试连接独立于 `server.config.json`。构建依赖已缓存时可加 Maven `-o` 离线运行。

**已有验证记录：** 2026-12-05 实施记录记载完整回归 47 项通过，随后增加逐支盘点/报损用例并完成定向回归，合计覆盖 48 个不同用例；前端构建通过，另有四角色页面检查及 31 项只读接口与权限检查。该记录包含验证范围和未覆盖边界。

**本次 README 更新：** 核对源码、依赖声明、配置和文档链接，未重新运行构建、数据库迁移、业务操作或全量测试。现存 Surefire 文件可能被后续定向执行覆盖，完整回归数量应以对应执行日志和实施记录为依据。

## 实现边界与文档

当前定位为本地课程设计原型。业务写事务使用数据库互斥行统一串行化，并配合资源行锁；已有一致性测试不能推导出生产规模吞吐能力。数据库约束的实际执行应按目标 MySQL 版本核验。

本地包装码管理尚未连接官方追溯平台；短信、微信及主管异常报告接口尚未接入。外院档案导入、知情签署、冷链采集、采购收费和完整机构内部岗位分权尚未形成对应完整业务。系统内无接种记录不能证明从未接种；实际程序参数和包装码来源需核实。

- [最近功能实施与验收记录](.dev_docs/temp_doc/09_已批准改进项实施与验收记录.md)：实现范围、迁移快照与历史验证；记录中的服务在线状态仅对应当时检查。
- [历史文档归档](.dev_docs/outdated/)：旧 README、需求、进度、测试指南、审批计划和答辩材料。原文未修改，部分相对链接已失效，不能直接作为当前版本操作依据。
- [原始答辩要求与报告模板](.dev_docs/不可修改/)：保留原始材料。

具体接口、字段和操作条件以当前源码为准；历史实施记录中指向旧审批报告与计划的链接可在归档目录内按原文件名查找。
