package com.outsmart247.scanner.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import com.outsmart247.scanner.domain.peso
import com.outsmart247.scanner.ui.common.BackButton
import com.outsmart247.scanner.ui.common.SearchField
import com.outsmart247.scanner.ui.theme.Slate
import com.outsmart247.scanner.ui.theme.YellowSoft
import com.outsmart247.scanner.ui.common.detail
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.outsmart247.scanner.AppContainer
import com.outsmart247.scanner.data.local.ProductEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(c: AppContainer) : ViewModel() {
    val query = MutableStateFlow("")
    val results = query.debounce(150).flatMapLatest { c.products.search(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    companion object {
        fun factory(c: AppContainer) = viewModelFactory { initializer { SearchViewModel(c) } }
    }
}

@Composable
fun SearchScreen(container: AppContainer, onBack: () -> Unit, onProduct: (ProductEntity) -> Unit, hint: String = "Tap a product to link a barcode to it") {
    val vm: SearchViewModel = viewModel(factory = SearchViewModel.factory(container))
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()

    Column(
        Modifier.fillMaxSize().background(Color.White).statusBarsPadding().imePadding().padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            BackButton(onBack)
            Column {
                Text("Search products", style = MaterialTheme.typography.headlineLarge)
                Text(hint, color = Slate)
            }
            SearchField(query, { vm.query.value = it })
        }
        if (results.isEmpty()) {
            Text(
                if (query.isBlank()) "No products yet. Sync from the home screen." else "No matches for \"$query\"",
                Modifier.padding(horizontal = 24.dp), color = Slate,
            )
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp)) {
            items(results, key = { it.id }) { p -> ProductRow(p, onClick = { onProduct(p) }) }
        }
    }
}

@Composable
fun ProductRow(p: ProductEntity, onClick: () -> Unit, selected: Boolean = false) {
    Surface(onClick = onClick, color = if (selected) YellowSoft else Color.Transparent, shape = MaterialTheme.shapes.medium) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(p.product, style = MaterialTheme.typography.titleSmall)
                if (p.detail().isNotBlank()) Text(p.detail(), style = MaterialTheme.typography.bodySmall, color = Slate)
                val extra = listOfNotNull(p.category, p.qty?.let { "${it.toInt()} in stock" }, "no barcode".takeIf { p.barcodes.isBlank() })
                Text(extra.joinToString(", "), style = MaterialTheme.typography.labelSmall, color = Slate)
            }
            Text(if (p.price == null) "No price" else peso(p.price), style = MaterialTheme.typography.titleLarge)
        }
    }
}
