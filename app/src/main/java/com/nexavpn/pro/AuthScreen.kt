package com.nexavpn.pro

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.LocalContext

/** Écran essai gratuit : nom, prénom, pays et token TEST-NVPN. Pas d'email ni de mot de passe. */
@Composable
fun TrialScreen(vm: AppViewModel, onBack: () -> Unit) {
    var code by remember { mutableStateOf("") }
    var first by remember { mutableStateOf("") }
    var last by remember { mutableStateOf("") }
    var country by remember { mutableStateOf<Countries.C?>(null) }
    var picking by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val t = vm.trial

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            painter = painterResource(R.drawable.ic_logo),
            contentDescription = "Logo NEXA VPN PRO",
            modifier = Modifier.size(84.dp).clip(RoundedCornerShape(22.dp))
                .border(1.dp, Brand.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
        )
        Text("Essai gratuit", color = TextC, fontSize = 24.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 16.dp))

        if (t == null) {
            Text(
                "Tu as un token VIP ou un forfait ? Pas besoin de t'inscrire : ton revendeur crée ton accès. " +
                    "Pour l'essai gratuit, il faut juste ton nom, ton prénom, ton pays et ton token d'essai.",
                color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp, bottom = 16.dp)
            )
            PanelCard {
                OutlinedTextField(code, { code = it.uppercase() }, label = { Text("Token d'essai (TEST-NVPN-...)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(first, { first = it }, label = { Text("Prénom") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                OutlinedTextField(last, { last = it }, label = { Text("Nom") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                OutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
                    Text(country?.let { "${it.flag}  ${it.name}" } ?: "Sélectionnez votre pays", color = if (country == null) Muted else TextC)
                }
                GradientButton(
                    text = if (vm.trialBusy) "Patiente..." else "S'inscrire",
                    enabled = !vm.trialBusy,
                    modifier = Modifier.padding(top = 16.dp)
                ) { vm.registerTrial(code, first, last, country?.code) }
                vm.trialMessage?.let { Text(it, color = Bad, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp)) }
            }
        } else {
            if (vm.justRegistered) {
                PanelCard(modifier = Modifier.padding(top = 12.dp)) {
                    Text("Yo ${t.first}, tu es inscrit ! 🎉", color = Brand, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("Muslim Tech Dev te souhaite la bienvenue. Suis le tuto pour bien utiliser l'application.",
                        color = TextC, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                    OutlinedButton(onClick = {
                        try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Config.TUTORIAL_URL))) } catch (_: Throwable) {}
                    }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) { Text("Voir le tuto", color = Brand) }
                    TextButton(onClick = { vm.dismissWelcome() }) { Text("Plus tard", color = Muted) }
                }
            }
            PanelCard(modifier = Modifier.padding(top = 12.dp)) {
                Text("${Countries.flag(t.country)}  ${t.first} ${t.last}", color = TextC, fontWeight = FontWeight.SemiBold)
                Text("Token : ${t.code}", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                val (txt, col) = when (vm.trialStatus) {
                    null -> "Vérification du statut..." to Muted
                    "approved" -> "Compte validé ✅" to Brand
                    "rejected" -> "Demande refusée. Contacte ton revendeur." to Bad
                    else -> "En attente de validation par l'administrateur ou ton revendeur ⏳" to Accent
                }
                Text(txt, color = col, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                if (vm.trialStatus != "approved") {
                    Text("Envoie ton identifiant d'appareil et ton token d'essai à la personne qui t'a donné le token pour qu'elle valide ton compte.",
                        color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                }
                vm.trialMessage?.let { Text(it, color = Bad, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
                Row(modifier = Modifier.padding(top = 6.dp)) {
                    TextButton(onClick = { vm.checkTrial() }, enabled = !vm.trialBusy) { Text(if (vm.trialBusy) "..." else "Actualiser", color = Accent) }
                    TextButton(onClick = { vm.clearTrial() }) { Text("Changer de token", color = Muted) }
                }
            }
            Spacer(Modifier.height(10.dp))
            DeviceIdCard(vm.deviceId)
            vm.freeServers.forEach { sv ->
                val lim = sv.optLong("daily_limit_bytes", 0L)
                val op = if (sv.isNull("sim_operator")) "" else sv.optString("sim_operator", "")
                val ctry = if (sv.isNull("country")) "" else sv.optString("country", "")
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, Brand.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                        .clickable { vm.useFreeServer(sv) }
                        .padding(12.dp)
                ) {
                    Text(sv.optString("name", "Serveur gratuit"), color = TextC, fontWeight = FontWeight.SemiBold)
                    Text(listOf(ctry, op, sv.optString("protocol", "").uppercase()).filter { it.isNotBlank() }.joinToString(" · "),
                        color = Muted, fontSize = 12.sp)
                    Text(if (lim > 0) "Limite : ${fmtBytes(lim)} / jour" else "Sans limite journalière", color = Accent, fontSize = 12.sp)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        TextButton(onClick = onBack) { Text("Retour : j'ai un token VIP", color = Accent) }
    }

    if (picking) CountryPicker(onPick = { country = it; picking = false }, onDismiss = { picking = false })
}

@Composable
private fun CountryPicker(onPick: (Countries.C) -> Unit, onDismiss: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val list = remember(q) {
        val t = q.trim().lowercase()
        if (t.isEmpty()) Countries.all else Countries.all.filter { it.name.lowercase().contains(t) || it.code.lowercase() == t }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
        title = { Text("Sélectionnez votre pays") },
        text = {
            Column {
                OutlinedTextField(q, { q = it }, label = { Text("Rechercher") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp).padding(top = 8.dp)) {
                    items(list, key = { it.code }) { c ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { onPick(c) }.padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(c.flag, fontSize = 22.sp)
                            Text(c.name, color = TextC, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
            }
        }
    )
}

