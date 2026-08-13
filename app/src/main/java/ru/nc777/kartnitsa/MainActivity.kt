package ru.nc777.kartnitsa

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalView
import android.view.WindowManager
import androidx.navigation.NavHostController
import androidx.navigation.compose.*
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import android.nfc.NfcAdapter
import androidx.compose.runtime.rememberCoroutineScope
import ru.nc777.kartnitsa.camera.CardScannerActivity
import ru.nc777.kartnitsa.data.CardEntity
import ru.nc777.kartnitsa.domain.*
import ru.nc777.kartnitsa.nfc.NfcMapper
import ru.nc777.kartnitsa.nfc.NfcReader
import ru.nc777.kartnitsa.ocr.CardNumberOcr
import ru.nc777.kartnitsa.ui.*
import ru.nc777.kartnitsa.ui.theme.KartnitsaTheme

private enum class CameraAction { SCAN, FRONT_PHOTO, BACK_PHOTO }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); enableEdgeToEdge(); setContent { KartnitsaTheme { KartnitsaApp() } } }
}

@Composable
fun KartnitsaApp(vm: MainViewModel = viewModel()) {
    val nav=rememberNavController(); val snackbar=remember { SnackbarHostState() }
    var exportWarning by remember { mutableStateOf(false) }
    var aboutDialog by remember { mutableStateOf(false) }
    val exportLauncher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(vm::export) }
    val importLauncher=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::import) }
    LaunchedEffect(Unit) {
        vm.messages.collect { snackbar.showSnackbar(it) }
    }
    LaunchedEffect(Unit) {
        vm.deleted.collect { card ->
            if(snackbar.showSnackbar("Карта удалена", "Вернуть", duration=SnackbarDuration.Long)==SnackbarResult.ActionPerformed) {
                vm.restore(card)
            } else {
                vm.finalizeDelete(card)
            }
        }
    }
    Scaffold(snackbarHost={SnackbarHost(snackbar)}) { padding ->
        NavHost(nav,"list",Modifier.padding(padding)) {
            composable("list") { ListScreen(vm, {nav.navigate("detail/$it")}, {nav.navigate("edit/0")},
                { exportWarning=true }, { importLauncher.launch(arrayOf("application/json","text/json")) }, { aboutDialog=true }) }
            composable("detail/{id}") { back -> DetailScreen(back.arguments?.getString("id")?.toLongOrNull() ?: 0,vm,nav) }
            composable("edit/{id}") { back -> EditorScreen(back.arguments?.getString("id")?.toLongOrNull() ?: 0,vm,nav) }
        }
    }
    if(exportWarning) AlertDialog(
        onDismissRequest={exportWarning=false},
        confirmButton={TextButton({exportWarning=false;exportLauncher.launch("kartnitsa-backup.json")}){Text("Продолжить")}},
        dismissButton={TextButton({exportWarning=false}){Text("Отмена")}},
        icon={Icon(Icons.Default.Warning,null)},
        title={Text("Экспорт содержит чувствительные данные")},
        text={Text("JSON-копия хранится без шифрования и содержит номера карт и заметки. Фотографии и ссылки на них не экспортируются. Храните файл в безопасном месте.")}
    )
    if(aboutDialog) AlertDialog(
        onDismissRequest={aboutDialog=false},
        confirmButton={TextButton({aboutDialog=false}){Text("Закрыть")}},
        icon={Icon(Icons.Default.Info,null)},
        title={Text("Картница")},
        text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Офлайн-приложение для хранения дисконтных, бонусных, клубных и других карт.")
            Text("© 2026 Гарипов Нияз Варисович")
        }}
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun ListScreen(vm:MainViewModel,onOpen:(Long)->Unit,onAdd:()->Unit,onExport:()->Unit,onImport:()->Unit,onAbout:()->Unit) {
    val state by vm.listState.collectAsStateWithLifecycle(); var menu by remember { mutableStateOf(false) }; var categories by remember { mutableStateOf(false) }
    Scaffold(
        topBar={TopAppBar(title={Text("Картница",fontWeight=FontWeight.Bold)},actions={
            IconButton({menu=true}){Icon(Icons.Default.MoreVert,"Меню")}
            DropdownMenu(menu,{menu=false}) { DropdownMenuItem({Text("Экспортировать JSON")},{menu=false;onExport()},leadingIcon={Icon(Icons.Default.Upload,"Экспорт")}); DropdownMenuItem({Text("Импортировать JSON")},{menu=false;onImport()},leadingIcon={Icon(Icons.Default.Download,"Импорт")}); HorizontalDivider(); DropdownMenuItem({Text("О приложении")},{menu=false;onAbout()},leadingIcon={Icon(Icons.Default.Info,"О приложении")}) }
        })},
        floatingActionButton={ExtendedFloatingActionButton(onClick=onAdd){Icon(Icons.Default.Add,"Добавить карту");Spacer(Modifier.width(8.dp));Text("Добавить")}}
    ){ pad -> Column(Modifier.padding(pad).fillMaxSize()) {
        OutlinedTextField(state.query,vm::setQuery,Modifier.padding(horizontal=16.dp).fillMaxWidth(),singleLine=true,label={Text("Поиск")},placeholder={Text("Название, организация или номер")},leadingIcon={Icon(Icons.Default.Search,null)},trailingIcon=if(state.query.isNotEmpty()) { { IconButton({vm.setQuery("")}){Icon(Icons.Default.Clear,"Очистить поиск")} } } else null)
        Row(Modifier.padding(horizontal=12.dp,vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            FilterChip(state.favoritesOnly,{vm.setFavoritesOnly(!state.favoritesOnly)},{Text("Избранные")},leadingIcon={Icon(Icons.Default.Star,null)})
            Box { FilterChip(state.category!=null,{categories=true},{Text(state.category?.title ?: "Все категории")},trailingIcon={Icon(Icons.Default.ArrowDropDown,null)}); DropdownMenu(categories,{categories=false}) { DropdownMenuItem({Text("Все категории")},{vm.setCategory(null);categories=false}); CardCategory.entries.forEach { c->DropdownMenuItem({Text(c.title)},{vm.setCategory(c);categories=false}) } } }
        }
        when {
            state.all.isEmpty()->EmptyState(Icons.Default.CreditCard,"Здесь появятся ваши карты","Добавьте первую карту — её номер будет скрыт в списке.")
            state.visible.isEmpty()->EmptyState(Icons.Default.SearchOff,"Ничего не найдено","Измените запрос или отключите фильтры.")
            else->LazyColumn(contentPadding=PaddingValues(16.dp,0.dp,16.dp,96.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) { items(state.visible,key={it.id}) { card->CardListItem(card,{onOpen(card.id)},{vm.toggleFavorite(card)}) } }
        }
    }}
}

@Composable private fun EmptyState(icon: androidx.compose.ui.graphics.vector.ImageVector,title:String,text:String) { Box(Modifier.fillMaxSize().padding(32.dp),contentAlignment=Alignment.Center){Column(horizontalAlignment=Alignment.CenterHorizontally){Icon(icon,null,Modifier.size(64.dp),tint=MaterialTheme.colorScheme.primary);Spacer(Modifier.height(16.dp));Text(title,style=MaterialTheme.typography.titleLarge);Text(text,Modifier.padding(top=8.dp),color=MaterialTheme.colorScheme.onSurfaceVariant)}} }

@Composable private fun CardListItem(card:CardEntity,onClick:()->Unit,onFavorite:()->Unit) {
    ElevatedCard(onClick=onClick,Modifier.fillMaxWidth()) { Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
        CardThumbnail(card)
        Column(Modifier.padding(start=14.dp).weight(1f)){
            Text(card.name,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold,maxLines=1)
            if(card.organization.isNotBlank())Text(card.organization,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1)
            Text(SavedDateFormatter.format(card.createdAt),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
        }
        IconButton(onFavorite){Icon(if(card.favorite)Icons.Default.Star else Icons.Default.StarBorder,if(card.favorite)"Убрать из избранного" else "Добавить в избранное",tint=if(card.favorite)MaterialTheme.colorScheme.tertiary else LocalContentColor.current)}
    }}
}

@Composable private fun CardThumbnail(card: CardEntity) {
    val modifier = Modifier.size(width=80.dp,height=52.dp).clip(RoundedCornerShape(12.dp))
    if(card.frontPhotoUri != null) {
        SubcomposeAsyncImage(
            model=ImageRequest.Builder(LocalContext.current).data(card.frontPhotoUri).size(240,156).crossfade(true).build(),
            contentDescription="Лицевая сторона карты ${card.name}",
            modifier=modifier,
            contentScale=ContentScale.Crop,
            loading={CardThumbnailPlaceholder(card,Modifier.fillMaxSize())},
            error={CardThumbnailPlaceholder(card,Modifier.fillMaxSize())},
        )
    } else CardThumbnailPlaceholder(card,modifier)
}

@Composable private fun CardThumbnailPlaceholder(card:CardEntity,modifier:Modifier) {
    Box(modifier.background(Color(card.color)),contentAlignment=Alignment.Center){
        Text(card.name.take(1).uppercase(),color=Color.White,style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
    }
}

@Composable private fun SecureWindowEffect() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? android.app.Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun DetailScreen(id:Long,vm:MainViewModel,nav:NavHostController) {
    SecureWindowEffect()
    val card by vm.card(id).collectAsStateWithLifecycle(initialValue=null); var deleteDialog by remember { mutableStateOf(false) }
    if(card==null){EmptyState(Icons.Default.CreditCardOff,"Карта не найдена","Возможно, она была удалена.");return}
    val c=card!!; Scaffold(topBar={TopAppBar({Text(c.name,maxLines=1)},navigationIcon={IconButton({nav.popBackStack()}){Icon(Icons.AutoMirrored.Filled.ArrowBack,"Назад")}},actions={IconButton({nav.navigate("edit/$id")}){Icon(Icons.Default.Edit,"Изменить")};IconButton({deleteDialog=true}){Icon(Icons.Default.Delete,"Удалить")}})}) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(),contentPadding=PaddingValues(16.dp,8.dp,16.dp,32.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
            item { BarcodeCard(c) }
            item { InfoCard("Номер карты",c.number) }
            if(c.organization.isNotBlank())item { InfoCard("Организация",c.organization) }
            if(c.note.isNotBlank())item { InfoCard("Заметка",c.note) }
            if(c.frontPhotoUri!=null)item { PhotoBlock("Лицевая сторона",c.frontPhotoUri) }
            if(c.backPhotoUri!=null)item { PhotoBlock("Обратная сторона",c.backPhotoUri) }
        }
    }
    if(deleteDialog) AlertDialog({deleteDialog=false},{TextButton({deleteDialog=false;vm.delete(c){nav.popBackStack("list",false)}}){Text("Удалить")}},dismissButton={TextButton({deleteDialog=false}){Text("Отмена")}},icon={Icon(Icons.Default.Warning,null)},title={Text("Удалить карту?")},text={Text("Карта «${c.name}» будет удалена. Действие можно отменить.")})
}

@Composable private fun BarcodeCard(card:CardEntity) {
    val format = CodeFormat.valueOf(card.codeFormat)
    var result by remember(card.number, format) { mutableStateOf<Result<ImageBitmap>?>(null) }
    LaunchedEffect(card.number, format) {
        result = withContext(Dispatchers.Default) {
            runCatching { BarcodeGenerator.generate(card.number, format) }
        }
    }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            Text(format.title,style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            when {
                result == null -> CircularProgressIndicator()
                result!!.isSuccess -> Image(result!!.getOrThrow(),"${format.title} карты",Modifier.fillMaxWidth().height(if(format==CodeFormat.QR_CODE)260.dp else 130.dp),contentScale=ContentScale.Fit)
                else -> Text(result!!.exceptionOrNull()?.message ?: "Не удалось создать код",color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(10.dp));Text(card.number,style=MaterialTheme.typography.titleMedium)
        }
    }
}
@Composable private fun InfoCard(label:String,value:String){OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(16.dp)){Text(label,style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary);Text(value,Modifier.padding(top=4.dp),style=MaterialTheme.typography.bodyLarge)}}}
@Composable private fun PhotoBlock(label:String,uri:String){Column{Text(label,style=MaterialTheme.typography.titleMedium);SubcomposeAsyncImage(uri,label,Modifier.padding(top=8.dp).fillMaxWidth().height(210.dp).clip(RoundedCornerShape(20.dp)),contentScale=ContentScale.Crop,loading={Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){CircularProgressIndicator()}},error={Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),contentAlignment=Alignment.Center){Column(horizontalAlignment=Alignment.CenterHorizontally){Icon(Icons.Default.BrokenImage,null);Text("Фото недоступно",Modifier.padding(top=8.dp))}}})}}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun EditorScreen(id:Long,vm:MainViewModel,nav:NavHostController) {
    SecureWindowEffect()
    val context=LocalContext.current
    val photoAccess=(context.applicationContext as KartnitsaApplication).photoAccessManager
    val state by vm.editorState.collectAsStateWithLifecycle()
    var errors by remember { mutableStateOf(ValidationResult()) }
    val busy by vm.busy.collectAsStateWithLifecycle()
    var categoryMenu by remember{mutableStateOf(false)}
    var formatMenu by remember{mutableStateOf(false)}
    var discardDialog by remember{mutableStateOf(false)}
    var pendingCameraAction by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingFrontUri by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingBackUri by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(id){vm.startEditor(id)}
    val ready=state as? EditorState.Ready
    fun replacePhoto(frontSide:Boolean,newUri:String?):Boolean {
        val current=ready ?: return false
        if(!vm.updateDraft(if(frontSide) current.draft.copy(frontPhotoUri=newUri) else current.draft.copy(backPhotoUri=newUri))) return false
        vm.reconcilePhotoAccess()
        return true
    }
    fun cleanupDraftPhotos() {
        pendingFrontUri?.let { photoAccess.removePendingCapture(it);PhotoStorage.deleteOwned(context,it) }
        pendingBackUri?.let { photoAccess.removePendingCapture(it);PhotoStorage.deleteOwned(context,it) }
    }
    fun leaveEditor(){cleanupDraftPhotos();vm.clearEditor();nav.popBackStack()}
    fun requestBack(){if(ready?.dirty==true)discardDialog=true else leaveEditor()}
    BackHandler(enabled=state is EditorState.Ready || pendingFrontUri!=null || pendingBackUri!=null){requestBack()}
    fun persist(uri:android.net.Uri?):String? {
        if(uri==null)return null
        val uriString=uri.toString()
        val alreadyPersisted=photoAccess.hasPersistedReadGrant(uriString)
        if(!photoAccess.recordPendingGrant(uriString)) {
            vm.showMessage("Не удалось сохранить постоянный доступ к фотографии")
            return null
        }
        return try {
            context.contentResolver.takePersistableUriPermission(uri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if(photoAccess.confirmGrant(uriString)) uriString else {
                if(PhotoCleanupPolicy.shouldRollbackNewGrant(alreadyPersisted)) context.contentResolver.releasePersistableUriPermission(uri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                vm.showMessage("Не удалось сохранить постоянный доступ к фотографии")
                null
            }
        } catch(_:SecurityException){
            photoAccess.cancelPendingGrant(uriString)
            vm.showMessage("Не удалось сохранить постоянный доступ к фотографии")
            null
        }
    }
    val front=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){u->persist(u)?.let { if(!replacePhoto(true,it)) vm.reconcilePhotoAccess() }}
    val back=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){u->persist(u)?.let { if(!replacePhoto(false,it)) vm.reconcilePhotoAccess() }}
    val scan=rememberLauncherForActivityResult(ScanContract()){result->
        if(result.contents!=null) ScanResultMapper.map(result.contents,result.formatName)
            .onSuccess { code->ready?.draft?.let { vm.updateDraft(it.copy(number=code.value,codeFormat=code.format)) };vm.showMessage("Код распознан") }
            .onFailure { vm.showMessage(it.message ?: "Код не распознан") }
    }
    val scanFront=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){result->
        val uri=pendingFrontUri.also { pendingFrontUri=null }
        if(result.resultCode==Activity.RESULT_OK && uri!=null && replacePhoto(true,uri)) photoAccess.removePendingCapture(uri)
        else { photoAccess.removePendingCapture(uri);PhotoStorage.deleteOwned(context,uri) }
    }
    val scanBack=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){result->
        val uri=pendingBackUri.also { pendingBackUri=null }
        if(result.resultCode==Activity.RESULT_OK && uri!=null && replacePhoto(false,uri)) photoAccess.removePendingCapture(uri)
        else { photoAccess.removePendingCapture(uri);PhotoStorage.deleteOwned(context,uri) }
    }
    val scope=rememberCoroutineScope()
    var ocrTempUri by rememberSaveable { mutableStateOf<String?>(null) }
    var ocrResult by remember { mutableStateOf<String?>(null) }
    val ocrScan=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){result->
        val uriString=ocrTempUri.also { ocrTempUri=null }
        if(result.resultCode==Activity.RESULT_OK && uriString!=null) {
            scope.launch {
                val bitmap=runCatching {
                    context.contentResolver.openInputStream(android.net.Uri.parse(uriString))?.use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
                PhotoStorage.deleteOcrUri(context,uriString)
                if(bitmap==null) { vm.showMessage("Не удалось прочитать снимок"); return@launch }
                if(!CardNumberOcr.init(context)) { vm.showMessage("Распознавание недоступно"); return@launch }
                val text=CardNumberOcr.recognize(bitmap)
                if(text.isNullOrBlank()) vm.showMessage("Номер не распознан. Попробуйте снова.") else ocrResult=text
            }
        } else if(uriString!=null) {
            PhotoStorage.deleteOcrUri(context,uriString)
        }
    }
    fun launchOcr() {
        runCatching {
            val uri=PhotoStorage.createOcrUri(context)
            ocrTempUri=uri.toString()
            ocrScan.launch(Intent(context,CardScannerActivity::class.java).putExtra(CardScannerActivity.EXTRA_TARGET_URI,uri.toString()))
        }.onFailure { vm.showMessage("Не удалось запустить камеру") }
    }
    val ocrPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        if(granted) launchOcr() else vm.showMessage("Для распознавания требуется разрешение камеры")
    }
    fun requestOcr() {
        if(ContextCompat.checkSelfPermission(context,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED) launchOcr()
        else ocrPermission.launch(Manifest.permission.CAMERA)
    }
    var nfcReading by remember { mutableStateOf(false) }
    fun startNfc() {
        val activity=context as? Activity ?: return
        val adapter=NfcAdapter.getDefaultAdapter(context)
        if(adapter==null) { vm.showMessage("Устройство не поддерживает NFC"); return }
        if(!adapter.isEnabled) { vm.showMessage("Включите NFC в настройках устройства"); return }
        nfcReading=true
        adapter.enableReaderMode(activity, { tag ->
            val mapping=NfcMapper.map(NfcReader.read(tag))
            activity.runOnUiThread {
                nfcReading=false
                runCatching { adapter.disableReaderMode(activity) }
                if(mapping.isEmpty) vm.showMessage("Не удалось прочитать данные с карты")
                else { ready?.draft?.let { vm.updateDraft(NfcMapper.applyMapping(it,mapping)) };vm.showMessage("Данные NFC добавлены") }
            }
        }, NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK, null)
    }
    DisposableEffect(Unit){
        onDispose {
            (context as? Activity)?.let { runCatching { NfcAdapter.getDefaultAdapter(context)?.disableReaderMode(it) } }
        }
    }
    fun launchCameraAction(action:CameraAction) {
        runCatching {
            when(action) {
                CameraAction.SCAN -> scan.launch(ScanOptions().apply {
                    setCaptureActivity(ScannerActivity::class.java)
                    setDesiredBarcodeFormats(listOf("CODE_128","EAN_13","QR_CODE"))
                    setPrompt("Наведите камеру на код карты")
                    setBeepEnabled(false)
                    setOrientationLocked(false)
                })
                CameraAction.FRONT_PHOTO -> PhotoStorage.createUri(context).also { pendingFrontUri=it.toString();check(photoAccess.addPendingCapture(it.toString()));scanFront.launch(Intent(context,CardScannerActivity::class.java).putExtra(CardScannerActivity.EXTRA_TARGET_URI,it.toString())) }
                CameraAction.BACK_PHOTO -> PhotoStorage.createUri(context).also { pendingBackUri=it.toString();check(photoAccess.addPendingCapture(it.toString()));scanBack.launch(Intent(context,CardScannerActivity::class.java).putExtra(CardScannerActivity.EXTRA_TARGET_URI,it.toString())) }
            }
        }.onFailure {
            when(action) {
                CameraAction.FRONT_PHOTO -> pendingFrontUri.also { pendingFrontUri=null }?.let { photoAccess.removePendingCapture(it);PhotoStorage.deleteOwned(context,it) }
                CameraAction.BACK_PHOTO -> pendingBackUri.also { pendingBackUri=null }?.let { photoAccess.removePendingCapture(it);PhotoStorage.deleteOwned(context,it) }
                CameraAction.SCAN -> Unit
            }
            vm.showMessage("Камера недоступна")
        }
    }
    val cameraPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        val action=pendingCameraAction?.let { runCatching { CameraAction.valueOf(it) }.getOrNull() }
        pendingCameraAction=null
        if(granted && action!=null) launchCameraAction(action) else vm.showMessage("Для камеры требуется разрешение")
    }
    fun requestCamera(action:CameraAction) {
        if(ContextCompat.checkSelfPermission(context,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED) launchCameraAction(action)
        else { pendingCameraAction=action.name;cameraPermission.launch(Manifest.permission.CAMERA) }
    }
    when(val current=state){
        EditorState.Loading->{Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){CircularProgressIndicator()};return}
        EditorState.NotFound->{NotFoundScreen(nav);return}
        is EditorState.Ready->{
            val d=current.draft
            Scaffold(topBar={TopAppBar({Text(if(id==0L)"Новая карта" else "Редактирование")},navigationIcon={IconButton(::requestBack){Icon(Icons.AutoMirrored.Filled.ArrowBack,"Назад")}},actions={TextButton(enabled=!busy,onClick={
                errors=CardValidator.validate(d)
                if(!errors.hasErrors) vm.save(d){saved->
                    pendingFrontUri=null;pendingBackUri=null
                    nav.navigate("detail/$saved"){popUpTo("list");launchSingleTop=true}
                }
            }){if(busy)CircularProgressIndicator(Modifier.size(20.dp),strokeWidth=2.dp)else Text("Сохранить")}})}) { pad ->
                LazyColumn(Modifier.padding(pad).fillMaxSize(),contentPadding=PaddingValues(16.dp,8.dp,16.dp,40.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    item{Field(d.name,{vm.updateDraft(d.copy(name=it))},"Название *",80,errors.nameError)}
                    item{Field(d.organization,{vm.updateDraft(d.copy(organization=it))},"Организация",80,errors.organizationError)}
                    item{SelectField("Категория",d.category.title,{categoryMenu=true}){DropdownMenu(categoryMenu,{categoryMenu=false}){CardCategory.entries.forEach{c->DropdownMenuItem({Text(c.title)},{vm.updateDraft(d.copy(category=c));categoryMenu=false})}}}}
                    item{SelectField("Формат кода",d.codeFormat.title,{formatMenu=true}){DropdownMenu(formatMenu,{formatMenu=false}){CodeFormat.entries.forEach{f->DropdownMenuItem({Text(f.title)},{vm.updateDraft(d.copy(codeFormat=f));formatMenu=false})}}}}
                    item{OutlinedButton({requestCamera(CameraAction.SCAN)},Modifier.fillMaxWidth().heightIn(min=48.dp)){Icon(Icons.Default.QrCodeScanner,"Сканировать код");Spacer(Modifier.width(8.dp));Text("Сканировать штрихкод или QR")}}
                    item{OutlinedButton(::startNfc,Modifier.fillMaxWidth().heightIn(min=48.dp)){Icon(Icons.Default.Nfc,"Считать по NFC");Spacer(Modifier.width(8.dp));Text("Считать по NFC")}}
                    item{OutlinedButton(::requestOcr,Modifier.fillMaxWidth().heightIn(min=48.dp)){Icon(Icons.Default.DocumentScanner,"Распознать номер");Spacer(Modifier.width(8.dp));Text("Распознать номер (OCR)")}}
                    item{Field(d.number,{vm.updateDraft(d.copy(number=it))},"Номер карты *",128,errors.numberError,if(d.codeFormat==CodeFormat.EAN_13)KeyboardType.Number else KeyboardType.Text)}
                    item{Field(d.note,{vm.updateDraft(d.copy(note=it))},"Заметка",1000,errors.noteError,singleLine=false,minLines=3)}
                    item {
                        Text("Цвет карты", style = MaterialTheme.typography.titleSmall)
                        val colors = listOf(
                            "Фиолетовый" to 0xFF6750A4,
                            "Бирюзовый" to 0xFF006A61,
                            "Красный" to 0xFFB3261E,
                            "Зелёный" to 0xFF386A20,
                            "Бордовый" to 0xFF7D5260,
                            "Синий" to 0xFF465D91,
                        )
                        Row(
                            Modifier.padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            colors.forEach { (name, color) ->
                                val selected = d.color == color
                                Box(
                                    Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color(color))
                                        .clickable { vm.updateDraft(d.copy(color = color)) }
                                        .semantics {
                                            contentDescription = "Выбрать цвет: $name"
                                            stateDescription = if (selected) "Выбран" else "Не выбран"
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (selected) Icon(Icons.Default.Check, null, tint = Color.White)
                                }
                            }
                        }
                    }
                    item{PhotoPickerRow("Лицевая сторона",d.frontPhotoUri,{requestCamera(CameraAction.FRONT_PHOTO)},{front.launch(arrayOf("image/*"))}){replacePhoto(true,null)}}
                    item{PhotoPickerRow("Обратная сторона",d.backPhotoUri,{requestCamera(CameraAction.BACK_PHOTO)},{back.launch(arrayOf("image/*"))}){replacePhoto(false,null)}}
                }
            }
        }
    }
    if(discardDialog) AlertDialog(
        onDismissRequest={discardDialog=false},
        confirmButton={TextButton({discardDialog=false;leaveEditor()}){Text("Не сохранять")}},
        dismissButton={TextButton({discardDialog=false}){Text("Продолжить редактирование")}},
        icon={Icon(Icons.Default.Warning,null)},
        title={Text("Отменить изменения?")},
        text={Text("Несохранённые изменения будут потеряны.")}
    )
    ocrResult?.let { recognized ->
        AlertDialog(
            onDismissRequest={ocrResult=null},
            confirmButton={TextButton({ready?.draft?.let { vm.updateDraft(it.copy(number=recognized.trim())) };ocrResult=null;vm.showMessage("Номер вставлен")}){Text("Вставить")}},
            dismissButton={TextButton({ocrResult=null}){Text("Отмена")}},
            icon={Icon(Icons.Default.DocumentScanner,null)},
            title={Text("Распознанный номер")},
            text={OutlinedTextField(recognized,{ocrResult=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("Номер карты")})}
        )
    }
    if(nfcReading) AlertDialog(
        onDismissRequest={},
        confirmButton={TextButton({nfcReading=false;(context as? Activity)?.let { runCatching { NfcAdapter.getDefaultAdapter(context)?.disableReaderMode(it) } }}){Text("Отмена")}},
        title={Text("Считывание NFC")},
        text={Text("Приложите карту к задней панели телефона…")}
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun NotFoundScreen(nav:NavHostController){Scaffold(topBar={TopAppBar({Text("Карта не найдена")},navigationIcon={IconButton({nav.popBackStack()}){Icon(Icons.AutoMirrored.Filled.ArrowBack,"Назад")}})}){pad->Box(Modifier.padding(pad).fillMaxSize(),contentAlignment=Alignment.Center){EmptyState(Icons.Default.CreditCardOff,"Карта не найдена","Возможно, она была удалена.")}}}

@Composable private fun Field(value:String,onValue:(String)->Unit,label:String,max:Int,error:String?,keyboard:KeyboardType=KeyboardType.Text,singleLine:Boolean=true,minLines:Int=1){OutlinedTextField(value,onValue,Modifier.fillMaxWidth(),label={Text(label)},singleLine=singleLine,minLines=minLines,isError=error!=null,supportingText={Text(error ?: "${value.length}/$max")},keyboardOptions=KeyboardOptions(keyboardType=keyboard))}
@Composable private fun SelectField(label:String,value:String,onClick:()->Unit,menu: @Composable ()->Unit){Box(Modifier.clickable(onClick=onClick)){OutlinedTextField(value,{},Modifier.fillMaxWidth(),enabled=false,label={Text(label)},trailingIcon={Icon(Icons.Default.ArrowDropDown,null)},colors=OutlinedTextFieldDefaults.colors(disabledTextColor=MaterialTheme.colorScheme.onSurface,disabledBorderColor=MaterialTheme.colorScheme.outline,disabledLabelColor=MaterialTheme.colorScheme.onSurfaceVariant,disabledTrailingIconColor=MaterialTheme.colorScheme.onSurfaceVariant));menu()}}
@Composable private fun PhotoPickerRow(label:String,uri:String?,camera:()->Unit,pick:()->Unit,remove:()->Unit){
    OutlinedCard(Modifier.fillMaxWidth()){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Icon(Icons.Default.Image,null)
                Column(Modifier.padding(horizontal=12.dp).weight(1f)){
                    Text(label,fontWeight=FontWeight.Medium)
                    Text(if(uri==null)"Фото не выбрано" else "Фото сохранено",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if(uri!=null)IconButton(remove){Icon(Icons.Default.Close,"Убрать фото: $label")}
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                OutlinedButton(camera,Modifier.weight(1f).heightIn(min=48.dp)){Icon(Icons.Default.PhotoCamera,"Сфотографировать: $label");Spacer(Modifier.width(6.dp));Text("Камера")}
                TextButton(pick,Modifier.weight(1f).heightIn(min=48.dp)){Icon(Icons.Default.PhotoLibrary,"Выбрать из галереи: $label");Spacer(Modifier.width(6.dp));Text("Галерея")}
            }
        }
    }
}
