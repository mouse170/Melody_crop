# MedleyCrop (Android 拍攝影片聲紋對齊與高音質換音工具)

純本機端運行的 Android 應用程式，專為 Samsung Galaxy S25（Android 17）與一般 Android 裝置設計。將手機已拍攝的影片聲音，透過本機聲紋指紋辨識對照已知歌曲（來自 YouTube / Instagram 下載的乾淨純音軌），自動精準對齊時間點並以無損畫質（`-c:v copy`）替換影片音軌後輸出至系統相簿。

## 核心功能
1. **拍攝影片與已知歌曲匯入**：
   - 支援從手機相簿選擇 MP4 / MOV 拍攝影片。
   - 支援從 YouTube／Instagram App 點擊「分享 → MedleyCrop」或批次貼上多行連結下載純音軌（M4A），內建一鍵更新 `yt-dlp` 與匯入 `cookies.txt`。
2. **純 Kotlin 聲紋星座指紋與多段對齊引擎**：
   - 採用類 Shazam 頻譜峰值星座指紋（6 對數頻帶 + 時間偏移直方圖投票），抵抗現場空間殘響、麥克風失真、腳步聲與掌聲。
   - 同時支援「單曲片段」與「多首歌曲連續串燒」辨識。
   - 結合短時 RMS 能量包絡零均值互相關（ZNCC）與次幀拋物線插值進行毫秒級對齊精修。
3. **預覽微調與混音控制**：
   - 內嵌 Media3 ExoPlayer 支援對比播放原影片與換音預覽影片。
   - 提供 `-50 ms`／`-10 ms`／`+10 ms`／`+50 ms` 偏移微調、替換區間拖曳（自動鎖定對拍）、現場原聲保留比例（0% 至 50%）與未匹配區段保留原聲開關。
4. **無損畫質直出相簿**：
   - FFmpeg `-c:v copy` 不重編碼視訊流，快速輸出 MP4 並透過 `MediaStore` 自動寫入 `Movies/MedleyCrop`。

## 建置與測試指令
```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
adb install -r "app\build\outputs\apk\debug\app-debug.apk"
```
