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

#include "UltimateLoader.h"

#include <QFile>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <QSaveFile>
#include <QCoreApplication>

#include <algorithm>

#include "Application.h"
#include "Version.h"
#include "minecraft/Component.h"
#include "minecraft/PackProfile.h"

namespace UltimateLoader {

const QString g_componentId = "io.github.gmwester.ultimateloader";
const QString g_leftOutFile = "left-out.json";

QString displayName()
{
    return "Ultimate Loader";
}

bool isInstalled(PackProfile& profile)
{
    const auto component = profile.getComponent(g_componentId);
    return component && component->isEnabled();
}

bool install(PackProfile& profile)
{
    if (const auto component = profile.getComponent(g_componentId)) {
        return component->isEnabled() || component->setEnabled(true);
    }
    return profile.installEmpty(g_componentId, displayName());
}

bool remove(PackProfile& profile)
{
    return !profile.getComponent(g_componentId) || profile.remove(g_componentId);
}

QString jarPath()
{
    return APPLICATION->getJarPath("UltimateLoader.jar");
}

ModLoaderType currentBase(PackProfile& profile)
{
    const auto loaders = profile.getModLoaders();
    // LiteLoader sits next to Forge, so it only counts when it is alone.
    for (const auto loader : { ModLoaderType::NeoForge, ModLoaderType::Forge, ModLoaderType::Quilt, ModLoaderType::Fabric,
                               ModLoaderType::LiteLoader }) {
        if (loaders.contains(loader)) {
            return loader;
        }
    }
    return ModLoaderType::invalid();
}

ModLoaderType chooseBase(const QString& gameVersion, const QSet<ModLoaderType>& available)
{
    // Forge and NeoForge come first: their mods need the changes those loaders make to the game, while Fabric mods can be brought over.
    // NeoForge was still finding its feet on 1.20.1, and mods for that version are made for Forge.
    const bool forgeFirst = gameVersion == "1.20.1";
    for (const auto loader : { forgeFirst ? ModLoaderType::Forge : ModLoaderType::NeoForge,
                               forgeFirst ? ModLoaderType::NeoForge : ModLoaderType::Forge, ModLoaderType::Fabric, ModLoaderType::Quilt,
                               ModLoaderType::LiteLoader }) {
        if (available.contains(loader)) {
            return loader;
        }
    }
    return ModLoaderType::invalid();
}

QList<ModLoaderType> usableLoaders(const ModLoaderType base)
{
    if (base == ModLoaderType::NeoForge) {
        return { ModLoaderType::NeoForge, ModLoaderType::Forge, ModLoaderType::Fabric, ModLoaderType::Quilt };
    }
    if (base == ModLoaderType::Forge) {
        return { ModLoaderType::Forge, ModLoaderType::NeoForge, ModLoaderType::Fabric, ModLoaderType::Quilt };
    }
    // Forge's mods need the changes Forge makes to the game, so nothing can take them in without it.
    if (base == ModLoaderType::Quilt) {
        return { ModLoaderType::Quilt, ModLoaderType::Fabric };
    }
    if (base == ModLoaderType::Fabric) {
        return { ModLoaderType::Fabric, ModLoaderType::Quilt };
    }
    return {};
}

int distance(const QStringList& gameVersions, const QSet<ModLoaderType>& loaders, const QString& game, const ModLoaderType base)
{
    const auto isForge = [](const ModLoaderType loader) { return loader == ModLoaderType::Forge || loader == ModLoaderType::NeoForge; };
    // The first version of NeoForge took the same mods as Forge, and Quilt takes those of Fabric.
    const bool native = loaders.contains(base) || (base == ModLoaderType::Quilt && loaders.contains(ModLoaderType::Fabric)) ||
                        (game == "1.20.1" && isForge(base) && std::ranges::any_of(loaders, isForge));
    const bool family = std::ranges::any_of(loaders, [&](const ModLoaderType loader) { return isForge(loader) == isForge(base); });
    const int byLoader = native ? 0 : family ? 1 : 2;

    constexpr int loaderSteps = 3;
    if (gameVersions.contains(game)) {
        return byLoader;
    }
    const auto familyOf = [](const QString& version) { return version.section('.', 0, 1); };
    int byGame = 3;
    for (const auto& version : gameVersions) {
        if (familyOf(version) == familyOf(game)) {
            byGame = 1;
            break;
        }
        if (Version(version) < Version(game)) {
            byGame = std::min(byGame, 2);
        }
    }
    return byGame * loaderSteps + byLoader;
}

namespace {
QString leftOutPath(const QString& gameRoot)
{
    return FS::PathCombine(gameRoot, "ultimate-loader", g_leftOutFile);
}

QJsonObject readLeftOut(const QString& gameRoot)
{
    QFile file(leftOutPath(gameRoot));
    return file.open(QFile::ReadOnly) ? QJsonDocument::fromJson(file.readAll()).object() : QJsonObject();
}
}  // namespace

QStringList leftOut(const QString& gameRoot)
{
    QStringList files;
    for (const auto& mod : readLeftOut(gameRoot).value("mods").toArray()) {
        files << mod.toObject().value("file").toString();
    }
    return files;
}

bool tryAgain(const QString& gameRoot, const QStringList& fileNames)
{
    auto list = readLeftOut(gameRoot);
    const auto mods = list.value("mods").toArray();
    QJsonArray kept;
    for (const auto& mod : mods) {
        if (!fileNames.contains(mod.toObject().value("file").toString())) {
            kept << mod;
        }
    }
    if (kept.size() == mods.size()) {
        return false;
    }
    if (kept.isEmpty()) {
        return QFile::remove(leftOutPath(gameRoot));
    }
    list["mods"] = kept;
    QSaveFile file(leftOutPath(gameRoot));
    return file.open(QFile::WriteOnly) && file.write(QJsonDocument(list).toJson()) > 0 && file.commit();
}

QString agentArgument(const QString& gameVersion, const ModLoaderType base, const QString& baseVersion)
{
    QStringList parts{ "game=" + gameVersion };
    if (base.isValid()) {
        parts << "loader=" + base.toString() << "loaderVersion=" + baseVersion;
    }
    parts << "side=client";
    return parts.join(',');
}

std::optional<QString> javaArgument(PackProfile& profile)
{
    if (!isInstalled(profile)) {
        return {};
    }
    const auto base = currentBase(profile);
    const auto baseVersion = base.isValid() ? profile.getComponentVersion(base.componentId().value()) : QString();
    return "-javaagent:" + jarPath() + "=" + agentArgument(profile.getComponentVersion("net.minecraft"), base, baseVersion);
}

}  // namespace UltimateLoader
