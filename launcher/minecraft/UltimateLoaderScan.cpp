// SPDX-License-Identifier: GPL-3.0-only
/*
 *  Ultimate Launcher - Minecraft Launcher
 *  Copyright (C) 2026 Ultimate Launcher Contributors
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, version 3.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

#include "UltimateLoaderScan.h"

#include <QFile>
#include <QStandardPaths>

#include "FileSystem.h"
#include "minecraft/MinecraftInstance.h"
#include "minecraft/PackProfile.h"
#include "minecraft/UltimateLoader.h"

UltimateLoaderScan::UltimateLoaderScan(MinecraftInstance* instance, QObject* parent) : QObject(parent), m_instance(instance)
{
    connect(&m_process, &QProcess::finished, this, &UltimateLoaderScan::processFinished);
    connect(&m_process, &QProcess::errorOccurred, this, [](const QProcess::ProcessError error) {
        qWarning() << "Ultimate Loader could not look at the mods:" << error;
    });
}

UltimateLoaderScan::~UltimateLoaderScan()
{
    m_process.disconnect(this);
    m_process.kill();
    m_process.waitForFinished(1000);
}

void UltimateLoaderScan::start()
{
    if (m_process.state() != QProcess::NotRunning) {
        m_again = true;
        return;
    }
    auto* profile = m_instance->getPackProfile();
    const auto base = UltimateLoader::currentBase(*profile);
    const auto jar = UltimateLoader::jarPath();
    auto java = FS::ResolveExecutable(m_instance->settings()->get("JavaPath").toString());
    if (java.isEmpty()) {
        java = QStandardPaths::findExecutable("java");
    }
    if (!UltimateLoader::isInstalled(*profile) || !base.isValid() || jar.isEmpty() || java.isEmpty()) {
        emit finished({});
        return;
    }
    m_process.start(java, { "-Xmx512m", "-Dfile.encoding=UTF-8", "-jar", jar, "scan", "--json", "--game-dir", m_instance->gameRoot(), "--game",
                            profile->getComponentVersion("net.minecraft"), "--loader", base.toString(), "--loader-version",
                            profile->getComponentVersion(base.componentId().value()) });
}

void UltimateLoaderScan::processFinished()
{
    if (m_again) {
        m_again = false;
        start();
        return;
    }
    const auto forecast = UltimateLoaderReport::parse(m_process.readAllStandardOutput());
    if (!forecast.isValid()) {
        qWarning() << "Ultimate Loader could not look at the mods:" << m_process.readAllStandardError();
    }
    QFile last(FS::PathCombine(m_instance->gameRoot(), "ultimate-loader", "report.json"));
    emit finished(last.open(QFile::ReadOnly) ? forecast.updatedBy(UltimateLoaderReport::parse(last.readAll())) : forecast);
}
