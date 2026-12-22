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

#pragma once

#include <QObject>
#include <QProcess>

#include "minecraft/UltimateLoaderReport.h"

class MinecraftInstance;

/// Asks Ultimate Loader what it would do with the mods of an instance. Nothing in the instance changes.
class UltimateLoaderScan : public QObject {
    Q_OBJECT
   public:
    explicit UltimateLoaderScan(MinecraftInstance* instance, QObject* parent = nullptr);
    ~UltimateLoaderScan() override;

   public slots:
    /// Does nothing when the instance does not use Ultimate Loader. A scan that is still going is followed by another.
    void start();

   signals:
    void finished(const UltimateLoaderReport& report);

   private slots:
    void processFinished();

   private:
    MinecraftInstance* m_instance;
    QProcess m_process;
    bool m_again = false;
};
