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

#include "UltimateLoaderReport.h"
#include "minecraft/UltimateLoader.h"

#include <QCoreApplication>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <optional>

namespace {
constexpr int g_knownFormat = 1;

std::optional<UltimateLoaderReport::Status> statusFrom(const QString& key)
{
    using enum UltimateLoaderReport::Status;
    if (key == "native") {
        return Native;
    }
    if (key == "translated") {
        return Translated;
    }
    if (key == "partial") {
        return Partial;
    }
    if (key == "skipped") {
        return Skipped;
    }
    return {};
}

QStringList strings(const QJsonValue& value)
{
    QStringList list;
    for (const auto& item : value.toArray()) {
        list << item.toString();
    }
    return list;
}
}  // namespace

UltimateLoaderReport UltimateLoaderReport::parse(const QByteArray& json)
{
    UltimateLoaderReport report;
    const auto root = QJsonDocument::fromJson(json).object();
    if (root.value("format").toInt() != g_knownFormat) {
        return report;
    }
    report.m_valid = true;
    report.m_remarks = strings(root.value("remarks"));
    const auto host = root.value("host").toObject();
    for (const auto* key : { "game", "loader", "loaderVersion" }) {
        report.m_host << host.value(QLatin1String(key)).toString();
    }
    for (const auto& value : root.value("mods").toArray()) {
        const auto mod = value.toObject();
        const auto status = statusFrom(mod.value("status").toString());
        if (!status) {
            continue;
        }
        report.m_entries.insert(mod.value("file").toString(),
                                Entry{ .size = mod.value("size").toInteger(),
                                       .madeFor = (mod.value("loader").toString() + ' ' + mod.value("madeFor").toString()).trimmed(),
                                       .status = *status,
                                       .notes = strings(mod.value("notes")),
                                       .happened = !root.value("forecast").toBool() });
    }
    return report;
}

UltimateLoaderReport UltimateLoaderReport::updatedBy(const UltimateLoaderReport& earlier) const
{
    auto result = *this;
    if (!earlier.m_valid || earlier.m_host != m_host) {
        return result;
    }
    for (auto it = result.m_entries.begin(); it != result.m_entries.end(); ++it) {
        const auto* before = earlier.find(it.key(), it->size);
        // A mod that was left out after a crash gets another chance as soon as the player asks for it.
        const bool pardoned = before != nullptr && before->status == Status::Skipped && it->status != Status::Skipped &&
                              before->notes.join(QString()).contains(UltimateLoader::g_leftOutFile);
        if (before != nullptr && !pardoned) {
            *it = *before;
        }
    }
    return result;
}

const UltimateLoaderReport::Entry* UltimateLoaderReport::find(const QString& fileName, const qint64 size) const
{
    const auto it = m_entries.constFind(fileName);
    return it == m_entries.constEnd() || it->size != size ? nullptr : &*it;
}

QString UltimateLoaderReport::title(const Entry& entry)
{
    if (!entry.happened && (entry.status == Status::Translated || entry.status == Status::Partial)) {
        return QCoreApplication::translate("UltimateLoaderReport", "Will be translated");
    }
    switch (entry.status) {
        case Status::Native:
            return QCoreApplication::translate("UltimateLoaderReport", "Runs as is");
        case Status::Translated:
            return QCoreApplication::translate("UltimateLoaderReport", "Translated");
        case Status::Partial:
            return QCoreApplication::translate("UltimateLoaderReport", "Parts missing");
        case Status::Skipped:
            return QCoreApplication::translate("UltimateLoaderReport", "Left out");
    }
    return {};
}
