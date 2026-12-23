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

#include <QSet>
#include <QString>
#include <optional>

#include "minecraft/ModLoaderType.h"

class PackProfile;

/**
 * Ultimate Loader runs in front of the instance's real mod loader and translates mods that were made for another loader or another
 * Minecraft version. In an instance it is a component without content: the launcher ships the loader itself and attaches it at launch,
 * so updating the launcher updates it everywhere.
 */
namespace UltimateLoader {

/// The component that marks an instance as using it.
extern const QString g_componentId;

QString displayName();

bool isInstalled(PackProfile& profile);
bool install(PackProfile& profile);
bool remove(PackProfile& profile);

/// The loader shipped with this launcher, or an empty string when the installation is incomplete.
QString jarPath();

/// The loader it runs in front of, or an invalid value when the instance has none.
ModLoaderType currentBase(PackProfile& profile);

/// The best loader to put underneath, out of those that exist for a game version. Invalid when there is none.
ModLoaderType chooseBase(const QString& gameVersion, const QSet<ModLoaderType>& available);

/// Every loader whose mods can be used on top of a base. The base's own comes first.
QList<ModLoaderType> usableLoaders(ModLoaderType base);

/// How far a build of a mod is from what an instance runs. 0 is one that was made for it, and less is better.
int distance(const QStringList& gameVersions, const QSet<ModLoaderType>& loaders, const QString& game, ModLoaderType base);

/// Where the loader notes down the mods a game could not start with, below its folder.
extern const QString g_leftOutFile;

/// The files of mods that are left out since a crash.
QStringList leftOut(const QString& gameRoot);

/// Takes mods off that list, so that the next start tries them again. Returns whether one of them was on it.
bool tryAgain(const QString& gameRoot, const QStringList& fileNames);

/// What the loader is told about the game that is starting.
QString agentArgument(const QString& gameVersion, ModLoaderType base, const QString& baseVersion);

/// The Java argument that attaches it. Empty when the instance does not use it.
std::optional<QString> javaArgument(PackProfile& profile);

}  // namespace UltimateLoader
