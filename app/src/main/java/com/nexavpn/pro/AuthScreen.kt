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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private enum class AuthMode { SIGNUP, LOGIN, FORGOT }

@Composable
fun AuthScreen(vm: AppViewModel) {
    var mode by remember { mutableStateOf(AuthMode.SIGNUP) }
    var first by remember { mutableStateOf("") }
    var last by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var pass2 by remember { mutableStateOf("") }
    var country by remember { mutableStateOf<Countries.C?>(null) }
    var picking by remember { mutableStateOf(false) }

    fun switch(m: AuthMode) { mode = m; vm.clearAuthMessages() }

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
        Text(
            when (mode) {
                AuthMode.SIGNUP -> "Créer un compte"
                AuthMode.LOGIN -> "Connexion"
                AuthMode.FORGOT -> "Mot de passe oublié"
            },
            color = TextC, fontSize = 24.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 16.dp)
        )
        Text(
            when (mode) {
                AuthMode.SIGNUP -> "Inscris-toi pour accéder à NEXA VPN PRO. L'administrateur valide ton compte avant l'accès aux serveurs gratuits."
                AuthMode.LOGIN -> "Content de te revoir."
                AuthMode.FORGOT -> "Saisis l'email de ton compte pour recevoir un lien de réinitialisation."
            },
            color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp, bottom = 16.dp)
        )

        PanelCard {
            if (mode == AuthMode.SIGNUP) {
                OutlinedTextField(first, { first = it }, label = { Text("Prénom") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(last, { last = it }, label = { Text("Nom") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
            OutlinedTextField(email, { email = it }, label = { Text("Adresse email") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            if (mode != AuthMode.FORGOT) {
                OutlinedTextField(pass, { pass = it }, label = { Text("Mot de passe") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
            if (mode == AuthMode.SIGNUP) {
                OutlinedTextField(pass2, { pass2 = it }, label = { Text("Confirmer le mot de passe") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                OutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
                    Text(country?.let { "${it.flag}  ${it.name}" } ?: "Sélectionnez votre pays", color = if (country == null) Muted else TextC)
                }
            }
            GradientButton(
                text = when {
                    vm.authBusy -> "Patiente..."
                    mode == AuthMode.SIGNUP -> "S'inscrire"
                    mode == AuthMode.LOGIN -> "Se connecter"
                    else -> "Envoyer le lien"
                },
                enabled = !vm.authBusy,
                modifier = Modifier.padding(top = 16.dp)
            ) {
                when (mode) {
                    AuthMode.SIGNUP -> vm.signUp(first, last, email, pass, pass2, country?.code)
                    AuthMode.LOGIN -> vm.signIn(email, pass)
                    AuthMode.FORGOT -> vm.recover(email)
                }
            }
            vm.authMessage?.let { Text(it, color = Bad, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp)) }
            vm.authInfo?.let { Text(it, color = Brand, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp)) }
        }

        Spacer(Modifier.height(10.dp))
        when (mode) {
            AuthMode.SIGNUP -> TextButton(onClick = { switch(AuthMode.LOGIN) }) { Text("J'ai déjà un compte : se connecter", color = Accent) }
            AuthMode.LOGIN -> {
                TextButton(onClick = { switch(AuthMode.FORGOT) }) { Text("Mot de passe oublié ?", color = Accent) }
                TextButton(onClick = { switch(AuthMode.SIGNUP) }) { Text("Créer un compte", color = Accent) }
            }
            AuthMode.FORGOT -> TextButton(onClick = { switch(AuthMode.LOGIN) }) { Text("Retour à la connexion", color = Accent) }
        }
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

/** Bandeau d'état du compte (en attente / validé / refusé). */
@Composable
fun AccountStatusCard(vm: AppViewModel) {
    val a = vm.account ?: return
    val st = vm.accountStatus
    PanelCard(modifier = Modifier.padding(top = 14.dp)) {
        Text("Compte : ${a.email}", color = TextC, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        val (txt, col) = when {
            st == null -> "Vérification du statut..." to Muted
            !st.active -> "Compte désactivé. Contacte le support." to Bad
            st.status == "approved" -> "Compte validé ✅ Accès aux serveurs gratuits." to Brand
            st.status == "rejected" -> "Inscription refusée. Contacte le support." to Bad
            st.status == "suspended" -> "Compte suspendu. Contacte le support." to Bad
            else -> "En attente de validation par l'administrateur ⏳" to Accent
        }
        Text(txt, color = col, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
        Row(modifier = Modifier.padding(top = 6.dp)) {
            TextButton(onClick = { vm.checkStatus() }) { Text("Actualiser", color = Accent) }
            TextButton(onClick = { vm.signOutAccount() }) { Text("Se déconnecter", color = Muted) }
        }
    }
}
