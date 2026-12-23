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

#include <QByteArray>
#include <QHash>
#include <QString>
#include <QStringList>

/// What Ultimate Loader said about each file in the mods folder.
class UltimateLoaderReport {
   public:
    enum class Status { Native, Translated, Partial, Skipped };

    struct Entry {
        qint64 size = 0;
        /// Loader and Minecraft version the mod was made for, such as "Fabric 1.16.5".
        QString madeFor;
        Status status = Status::Native;
        QStringList notes;
        /// Whether this is how a start went, and not only what is expected of the next one.
        bool happened = false;
    };

    /// Never fails. Anything that is not a report gives an invalid one.
    static UltimateLoaderReport parse(const QByteArray& json);

    bool isValid() const { return m_valid; }
    const QStringList& remarks() const { return m_remarks; }

    /// Returns null when the report does not cover this exact file.
    const Entry* find(const QString& fileName, qint64 size) const;

    /// This report with the results of an earlier start put in, where they are about the same files, game and loader.
    UltimateLoaderReport updatedBy(const UltimateLoaderReport& earlier) const;

    /// A few words for the mods list.
    static QString title(const Entry& entry);

   private:
    bool m_valid = false;
    /// Game and loader it is about.
    QStringList m_host;
    QStringList m_remarks;
    QHash<QString, Entry> m_entries;
};
