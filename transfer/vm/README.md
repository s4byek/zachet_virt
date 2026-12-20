# Запуск в VirtualBox с браузером на Windows

Этот способ годится, если доступна своя Ubuntu с Docker либо установлен Vagrant с подходящим box. Нужен интернет. Чужие машины и службы аудитории не меняю.

## Если уже есть своя Ubuntu

На выключенной ВМ открой «Настройки → Сеть → Адаптер 1». Выбери NAT. В разделе «Дополнительно → Проброс портов» добавь пять TCP-правил. IP хоста 127.0.0.1, IP гостя пустой, номера слева и справа одинаковые. Для каждого правила нужно уникальное имя. Используй один столбец целиком.

| Сервис | Основной | Резервный |
|---|---:|---:|
| СОП | 37481 | 38671 |
| Keycloak | 37482 | 38672 |
| Jenkins | 37483 | 38673 |
| Grafana | 37484 | 38674 |
| Prometheus | 37485 | 38675 |

Если нельзя занять порты Windows, в Ubuntu с рабочим столом оставь NAT без проброса и пользуйся гостевым браузером. Для демонстрации с Windows нужны именно пробросы. Открой терминал Ubuntu через меню приложений. Проверь доступ к Docker командами ниже. Если версия Server недоступна, понадобится запущенный Docker и разрешение работать с ним.

## Если создаёшь Ubuntu через Vagrant

Для этого способа нужны VirtualBox, Vagrant, локальный box ubuntu/jammy64 версии 1.0.0, интернет для apt. В PowerShell из папки с Jenkinsfile:

```powershell
Set-Location transfer/vm
$env:VAGRANT_DOTFILE_PATH = Join-Path $env:LOCALAPPDATA 'sop-reservation-vagrant'
vagrant box list
vagrant up --provider=virtualbox
vagrant ssh
```

Если нужного box нет, не рассчитывай на этот способ без предварительной подготовки. При конфликте до vagrant up задай `$env:SOP_VM_PORT='38671'`. В настройках по умолчанию 6144 МБ и 2 CPU. На слабом ПК перед запуском можно попробовать `$env:SOP_VM_RAM='4096'`. SSH занимает 37422. Повторяй те же переменные в новых окнах PowerShell. Vagrant самостоятельно настраивает NAT и создаёт пустой каталог ~/sop. Если терминал Ubuntu открыт через рабочий стол, можно сразу перейти к следующему шагу.

## В терминале Ubuntu

```bash
docker version
docker compose version
docker ps
cd ~
git clone -b exam-ready https://github.com/s4byek/zachet_virt.git sop
cd ~/sop
git switch -c show origin/exam-base
git restore --source=origin/exam-ready --worktree -- .
git status --short
```

Эти команды рассчитаны на отсутствующую или пустую папку ~/sop. Если внутри уже твой проект, пропусти clone, switch и restore. В домашней ВМ sop-reservation код и .env есть. Для первого запуска в свежей копии выполнить:

```bash
bash transfer/ports.sh 37481
echo BIND_IP=0.0.0.0 >> .env
docker compose -f compose.jenkins.yaml up -d --build
```

При резервных пробросах замени 37481 на 38671. Строку BIND_IP добавляй только один раз внутри своей ВМ с NAT для доступа с Windows. Если браузер только внутри Ubuntu, оставь привязку по умолчанию и пропусти echo. Не включай сетевой мост.

После инициализации Jenkins:

```bash
docker compose -f compose.jenkins.yaml exec -T jenkins cat /var/jenkins_home/secrets/sop-admin-password
docker compose -f compose.exam.yaml ps -a
```

Открой http://localhost:37483 в Windows. Логин admin. Дальше см. [порядок показа](../../README.md). Команды Docker выполняй в Ubuntu, там же редактируй файлы. Нагрузка из Ubuntu запускается командой `python3 transfer/traffic.py 37481`. На Windows можно запустить transfer/traffic.ps1 из отдельной копии кода.

При смене портов на уже настроенной ВМ сначала поменяй пробросы, затем в ~/sop выполни `bash transfer/vm/range.sh 38671`. Скрипт сохраняет копию .env, меняет пять портов и пересоздаёт Jenkins из уже имеющегося образа. Для возврата используй 37481. После показа в своей Ubuntu выполни `sudo poweroff`.
