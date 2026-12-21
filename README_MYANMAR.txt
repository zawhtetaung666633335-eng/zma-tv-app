============================================================
ZMA Customer Display — Android TV App (GitHub Actions APK Build)
============================================================

★ Android Studio မလိုဘဲ GitHub ပေါ်တွင် APK ထုတ်နည်း (အခမဲ့)
------------------------------------------------------------
1. https://github.com/new တွင် Repository အသစ်တစ်ခု ဖန်တီးပါ (ဥပမာ: zma-customer-display-tv)။
2. ဤ ZIP ဖိုင်ကို Extract လုပ်ပြီး ZMA_CustomerDisplay_AndroidTV Folder ထဲရှိ ဖိုင်အားလုံးကို
   (hidden folder ဖြစ်သော .github/workflows/build-apk.yml အပါအဝင်) GitHub Repo သို့ Push လုပ်ပါ:
      cd ZMA_CustomerDisplay_AndroidTV
      git init
      git add .
      git commit -m "Initial Android TV Customer Display app"
      git branch -M main
      git remote add origin https://github.com/<YOUR_USERNAME>/zma-customer-display-tv.git
      git push -u origin main
3. Push ပြီးသည်နှင့် GitHub Repo ၏ "Actions" Tab သို့ ဝင်ကြည့်ပါ။
4. "Build Android TV APK" Workflow အစိမ်းရောင် ✓ ဖြစ်သွားလျှင် နှိပ်ဝင်ပြီး
   အောက်ဆုံးရှိ "Artifacts" မှ "ZMA-CustomerDisplay-TV-APK" ကို ဒေါင်းလုဒ်ဆွဲပါ။
5. ဒေါင်းလုဒ်ရလာသော ZMA-CustomerDisplay-TV.apk ကို USB Stick (သို့) ADB ဖြင့်
   Android TV တွင် တစ်ကြိမ်တည်း Install လုပ်ထားလိုက်ပါ။

★ PC တွင် customer_display.php ပြင်လျှင် APK ထပ်ထုတ်စရာမလိုပါ
------------------------------------------------------------
- TV App သည် PC Server မှ customer_display.php ကို တိုက်ရိုက် Live ဖတ်ပြပြီး
  ၁၅ စက္ကန့်တစ်ခါ Code ပြောင်းလဲမှုကို စစ်၍ အလိုအလျောက် Refresh လုပ်ပေးပါသည်။
- TV Remote မှ MENU / BACK (သို့) OK ၃ ချက်နှိပ်၍ ဆိုင်ခွဲ IP နှင့် Zoom ချိန်နိုင်ပါသည်။
