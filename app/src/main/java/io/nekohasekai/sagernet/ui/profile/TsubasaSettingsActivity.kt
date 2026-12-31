/******************************************************************************
 *                                                                            *
 * Copyright (C) 2021 by nekohasekai <contact-sagernet@sekai.icu>             *
 *                                                                            *
 * This program is free software: you can redistribute it and/or modify       *
 * it under the terms of the GNU General Public License as published by       *
 * the Free Software Foundation, either version 3 of the License, or          *
 *  (at your option) any later version.                                       *
 *                                                                            *
 * This program is distributed in the hope that it will be useful,            *
 * but WITHOUT ANY WARRANTY; without even the implied warranty of             *
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the              *
 * GNU General Public License for more details.                               *
 *                                                                            *
 * You should have received a copy of the GNU General Public License          *
 * along with this program. If not, see <http://www.gnu.org/licenses/>.       *
 *                                                                            *
 ******************************************************************************/

package io.nekohasekai.sagernet.ui.profile

import android.os.Bundle
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceFragmentCompat
import io.nekohasekai.sagernet.Key
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.EditorCache
import io.nekohasekai.sagernet.fmt.tsubasa.TsubasaBean

class TsubasaSettingsActivity : ProfileSettingsActivity<TsubasaBean>() {

    override fun createEntity() = TsubasaBean()

    override fun TsubasaBean.init() {
        EditorCache.profileName = name
        EditorCache.serverAddress = serverAddress
        EditorCache.serverPort = serverPort
        EditorCache.serverPassword = password
        EditorCache.serverProtocol = transport
        EditorCache.tsubasaObfs = obfs
        EditorCache.tsubasaLook = look
        EditorCache.serverSNI = sni
        EditorCache.tsubasaVia = via
        EditorCache.tsubasaIp = ip
        EditorCache.tsubasaAlso = also
        EditorCache.tsubasaPorts = ports
        EditorCache.tsubasaHello = hello
    }

    override fun TsubasaBean.serialize() {
        name = EditorCache.profileName
        serverAddress = EditorCache.serverAddress
        serverPort = EditorCache.serverPort
        password = EditorCache.serverPassword
        transport = EditorCache.serverProtocol
        obfs = EditorCache.tsubasaObfs
        look = EditorCache.tsubasaLook
        sni = EditorCache.serverSNI
        via = EditorCache.tsubasaVia
        ip = EditorCache.tsubasaIp
        also = EditorCache.tsubasaAlso
        ports = EditorCache.tsubasaPorts
        hello = EditorCache.tsubasaHello
    }

    override fun PreferenceFragmentCompat.createPreferences(
        savedInstanceState: Bundle?,
        rootKey: String?,
    ) {
        addPreferencesFromResource(R.xml.tsubasa_preferences)
        findPreference<EditTextPreference>(Key.SERVER_PASSWORD)!!.bindPasswordPreference()
    }

}
