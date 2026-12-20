#!/bin/bash
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive NEEDRESTART_MODE=a
install -d -o vagrant -g vagrant /home/vagrant/sop
echo 'preserve_hostname: true' >/etc/cloud/cloud.cfg.d/99-sop-hostname.cfg
apt-get -o Acquire::Retries=3 update
apt-get -o Acquire::Retries=3 -y --no-install-recommends install docker.io docker-compose-v2 docker-buildx
usermod -aG docker vagrant
systemctl enable --now docker
docker version
docker compose version

apt-get -o Acquire::Retries=3 -y --no-install-recommends install \
  xserver-xorg x11-xserver-utils x11-utils dbus-x11 lightdm lightdm-gtk-greeter \
  xfce4 xfce4-terminal fonts-dejavu-core falkon mousepad git-gui gitk xdg-utils
install -d /etc/lightdm/lightdm.conf.d
cat >/etc/lightdm/lightdm.conf.d/60-sop.conf <<'EOF'
[Seat:*]
autologin-user=vagrant
autologin-user-timeout=0
user-session=xfce
EOF
cat >/etc/xdg/autostart/sop-display.desktop <<'EOF'
[Desktop Entry]
Type=Application
Name=SOP display
Exec=xrandr --output Virtual-1 --mode 1280x800
OnlyShowIn=XFCE;
EOF
systemctl set-default graphical.target
systemctl restart lightdm
