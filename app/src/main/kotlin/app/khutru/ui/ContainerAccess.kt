package app.khutru.ui

import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.CreationExtras
import app.khutru.AppContainer
import app.khutru.KhutruApp

/** Lets ViewModel factories reach the app's dependency container. */
fun CreationExtras.container(): AppContainer = (this[APPLICATION_KEY] as KhutruApp).container
