# Private Chat — setup guide

Shudhu 2 joner chat: tomar Android phone-e **APK**, wife-er iPhone-e
**browser link** (home screen-e add korle app-er moto icon hobe).
App khulle age PIN, tarpor chat. Notification nai — oporjon online
thakle PIN screen-e ar chat-er upore **nil dot** dekhabe.

Chat cholar jonno pichone ekta free Supabase backend lagbe.
Nicher step gulo phone thekei kora jabe, motamuti 10 minute lagbe.

## Step 1: Supabase project banao
1. Browser-e **supabase.com**-e jao, free account khulo (Google diyeo hobe).
2. **New project** chap dao. Naam dao `private-chat`, region
   **Singapore** choose koro.
3. Ekta database password chaibe — strong ekta diye **likhe rakho**
   (ei password amake dewar dorkar nai).
4. Project toiri hote 1–2 minute lagbe.

## Step 2: Database table banao
1. Bame menu theke **SQL Editor** khulo.
2. `database/setup.sql` file-er puro lekha copy kore paste koro.
3. **Run** chap dao. "Success" dekhale hoye geche.

## Step 3: 2 ta login user banao
1. Bame menu theke **Authentication → Users**-e jao.
2. **Add user → Create new user** diye prothom user banao
   (tomar email + password). "Auto Confirm User" ON rekho.
3. Ek-i vabe wife-er jonno dwitiyo user banao
   (wife-er email + alada password).
4. **Khub important:** **Authentication → Sign In / Providers → Email**-e
   giye **"Allow new users to sign up" OFF** kore dao. Eta off na korle
   baire theke keu account khule chat porte parbe.

## Step 4: Amake 2 ta jinis pathao
1. Bame niche **Settings (gear icon) → API**-te jao.
2. **Project URL** (`https://....supabase.co`) copy kore pathao.
3. **anon public** key-ta copy kore pathao.
4. ⚠️ **service_role key kokhonoi pathabe na** — ota gopon, karo sathe
   share korar jinis na. Shudhu URL ar anon key-i lagbe.

## Step 5: Tarpor ja hobe (ami korbo)
1. URL + anon key web chat (`web/index.html`) ar Android app
   (`android/.../Config.kt`) — duita tei bosiye dibo.
2. Web chat-ta host kore wife-er link baniye dibo, ar sei link
   tomar app-er vitoreo bosiye dibo (🔗 button diye share korte parba).
3. GitHub Actions diye APK build kore dibo — tumi install korba.
4. Wife link-ta iPhone Safari-te khule **Share → Add to Home Screen**
   korbe. Tarpor duijonei prothombar nijer PIN set kore, ekbar
   email/password diye login korlei chat shuru.

## Mone rakho
- PIN tumi nije phone-e set korba, amake bolar dorkar nai.
- PIN vule gele app delete kore abar install korte hobe
  (chat history server-e thakbe, hariye jabe na).
- Duijon ek-i somoy app khula rakhle message 2 second-er moddhe jabe.
- App bondho thakle kono notification asbe na (tomar chawa motoi);
  oporjon online kina bujhba app khulle nil dot dekhe.
