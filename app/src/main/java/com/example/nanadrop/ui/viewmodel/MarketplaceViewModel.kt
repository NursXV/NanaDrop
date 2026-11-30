package com.example.nanadrop.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.nanadrop.data.DigitalProduct
import com.example.nanadrop.data.local.ListingEntity
import com.example.nanadrop.data.local.MarketplaceDatabase
import com.example.nanadrop.data.local.OrderEntity
import com.example.nanadrop.data.local.UserPreferencesRepository
import com.example.nanadrop.data.local.UserProfile
import com.example.nanadrop.data.local.WalletEntity
import com.example.nanadrop.data.repository.LocalMarketplaceRepository
import com.example.nanadrop.data.repository.WalletRepository
import com.example.nanadrop.ui.util.asCurrency
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.net.Uri
import com.example.nanadrop.data.storage.ExportedListing
import com.example.nanadrop.data.storage.ListingsFileStorage

class MarketplaceViewModel(application: Application) : AndroidViewModel(application) {

    class Factory(private val application: Application) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(MarketplaceViewModel::class.java)) {
                return MarketplaceViewModel(application) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }


    private val repository: LocalMarketplaceRepository
    private val walletRepository: WalletRepository
    private val userPreferencesRepository = UserPreferencesRepository(application)

    val currentUserName = "You (CurrentUser)"

    val allListings: StateFlow<List<ListingEntity>>
    val allOrders: StateFlow<List<OrderEntity>>

    val purchases: StateFlow<List<OrderEntity>>
    val sales: StateFlow<List<OrderEntity>>

    // DataStore Preference Flows
    val hideSoldListings: StateFlow<Boolean> = userPreferencesRepository.hideSoldListings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = false
    )

    val isDarkMode: StateFlow<Boolean> = userPreferencesRepository.isDarkMode.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = false
    )

    val allowEditAllListings: StateFlow<Boolean> =
        userPreferencesRepository.allowEditAllListings.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = false
        )

    val userProfile: StateFlow<UserProfile> = userPreferencesRepository.userProfile.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = UserProfile()
    )

    /**
     * The one and only wallet. Backed by Room so the marketplace, cart, orders and wallet
     * screens all read the exact same balances.
     */
    val wallet: StateFlow<WalletEntity?>

    /** Convenience view of [wallet] for price checks (null wallet is treated as 0.0). */
    val availableBalance: StateFlow<Double>

    // Dialog & Editing State
    private val _isDialogOpen = MutableStateFlow(false)
    val isDialogOpen: StateFlow<Boolean> = _isDialogOpen.asStateFlow()

    private val _editingListing = MutableStateFlow<ListingEntity?>(null)
    val editingListing: StateFlow<ListingEntity?> = _editingListing.asStateFlow()

    // Filter, Search, Sort & User Listing state
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedCategory = MutableStateFlow("All")
    val selectedCategory: StateFlow<String> = _selectedCategory.asStateFlow()

    private val _sortOption = MutableStateFlow("Newest")
    val sortOption: StateFlow<String> = _sortOption.asStateFlow()

    private val _onlyUserListings = MutableStateFlow(false)
    val onlyUserListings: StateFlow<Boolean> = _onlyUserListings.asStateFlow()

    val filteredListings: StateFlow<List<ListingEntity>>

    init {
        val db = MarketplaceDatabase.getDatabase(application)
        repository = LocalMarketplaceRepository(db.listingDao(), db.orderDao())
        walletRepository = WalletRepository(db.walletDao())
        viewModelScope.launch { walletRepository.wallet() }

        wallet = walletRepository.getWallet().stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

        availableBalance = wallet
            .map { it?.availableBalance ?: 0.0 }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = 0.0
            )

        allListings = repository.allListings.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

        allOrders = repository.allOrders.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

        purchases = combine(repository.allOrders, userProfile) { orders, profile ->
            val name = profile.displayName
            orders.filter { order ->
                order.buyerName == name || order.buyerName == currentUserName || order.buyerName == "User"
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

        sales = combine(repository.allOrders, userProfile) { orders, profile ->
            val name = profile.displayName
            orders.filter { order ->
                order.sellerName == name || order.sellerName == currentUserName || order.sellerName == "Alex_Gamer"
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

        filteredListings = combine(
            allListings,
            _searchQuery,
            _selectedCategory,
            hideSoldListings,
            _onlyUserListings,
            _sortOption,
            userProfile
        ) { flowArray ->
            @Suppress("UNCHECKED_CAST")
            val listings = flowArray[0] as List<ListingEntity>
            val query = flowArray[1] as String
            val category = flowArray[2] as String
            val hideSold = flowArray[3] as Boolean
            val userOnly = flowArray[4] as Boolean
            val sort = flowArray[5] as String
            val profile = flowArray[6] as UserProfile

            val filtered = listings.filter { listing ->
                val matchesQuery = listing.title.contains(query, ignoreCase = true) ||
                        listing.description.contains(query, ignoreCase = true) ||
                        listing.sellerName.contains(query, ignoreCase = true)
                val matchesCategory =
                    category == "All" || listing.category.equals(category, ignoreCase = true)
                val matchesSoldFilter = !hideSold || !listing.isSold
                val isOwned = isListingOwnedByUserWithProfile(listing, profile)
                val matchesUserOnly = !userOnly || isOwned
                matchesQuery && matchesCategory && matchesSoldFilter && matchesUserOnly
            }

            when (sort) {
                "Price: Low to High" -> filtered.sortedBy { it.price }
                "Price: High to Low" -> filtered.sortedByDescending { it.price }
                else -> filtered.sortedByDescending { it.id } // "Newest"
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setSelectedCategory(category: String) {
        _selectedCategory.value = category
    }

    fun setSortOption(option: String) {
        _sortOption.value = option
    }

    fun toggleOnlyUserListings(enabled: Boolean) {
        _onlyUserListings.value = enabled
    }

    fun toggleHideSoldListings(hide: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            userPreferencesRepository.setHideSoldListings(hide)
        }
    }

    fun toggleDarkMode(darkMode: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            userPreferencesRepository.setDarkMode(darkMode)
        }
    }

    fun toggleAllowEditAllListings(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            userPreferencesRepository.setAllowEditAllListings(enabled)
        }
    }

    fun isListingOwnedByUser(listing: ListingEntity): Boolean {
        return isListingOwnedByUserWithProfile(listing, userProfile.value)
    }

    private fun isListingOwnedByUserWithProfile(
        listing: ListingEntity,
        profile: UserProfile
    ): Boolean {
        val currentName = profile.displayName.trim()
        val seller = listing.sellerName.trim()

        if (seller.equals("SonyDigital", ignoreCase = true) || seller.equals(
                "ProSeller99",
                ignoreCase = true
            )
        ) {
            return false
        }

        return listing.isUserListing ||
                seller.equals(currentName, ignoreCase = true) ||
                seller.equals("Alex River", ignoreCase = true) ||
                seller.equals("Alex_Gamer", ignoreCase = true) ||
                seller.equals(currentUserName, ignoreCase = true) ||
                seller.equals("User", ignoreCase = true)
    }

    fun updateDisplayName(displayName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            userPreferencesRepository.updateDisplayName(displayName)
        }
    }

    fun updateBio(bio: String) {
        viewModelScope.launch(Dispatchers.IO) {
            userPreferencesRepository.updateBio(bio)
        }
    }

    fun updateProfile(displayName: String, bio: String) {
        viewModelScope.launch(Dispatchers.IO) {
            userPreferencesRepository.updateProfile(displayName, bio)
        }
    }

    fun openCreateDialog() {
        _editingListing.value = null
        _isDialogOpen.value = true
    }

    fun openEditDialog(listing: ListingEntity) {
        _editingListing.value = listing
        _isDialogOpen.value = true
    }

    fun closeDialog() {
        _isDialogOpen.value = false
        _editingListing.value = null
    }

    fun saveListing(
        id: Long = 0,
        title: String,
        category: String,
        price: Double,
        sellerName: String,
        description: String,
        platform: String,
        isUserListing: Boolean = true,
        isSold: Boolean = false
    ) {
        val currentName = userProfile.value.displayName.ifBlank { currentUserName }
        val effectiveSellerName = sellerName.ifBlank { currentName }
        val isOwner = isUserListing ||
                effectiveSellerName.equals(currentName, ignoreCase = true) ||
                effectiveSellerName.equals("Alex River", ignoreCase = true) ||
                effectiveSellerName.equals("Alex_Gamer", ignoreCase = true)
        viewModelScope.launch {
            if (id == 0L) {
                val newListing = ListingEntity(
                    title = title,
                    category = category,
                    price = price,
                    sellerName = effectiveSellerName,
                    description = description,
                    platform = platform,
                    isUserListing = isOwner,
                    isSold = isSold
                )
                repository.insertListing(newListing)
            } else {
                val updatedListing = ListingEntity(
                    id = id,
                    title = title,
                    category = category,
                    price = price,
                    sellerName = effectiveSellerName,
                    description = description,
                    platform = platform,
                    isUserListing = isOwner,
                    isSold = isSold
                )
                repository.updateListing(updatedListing)
            }
            closeDialog()
        }
    }

    fun toggleSoldStatus(listing: ListingEntity) {
        viewModelScope.launch {
            val updated = listing.copy(isSold = !listing.isSold)
            repository.updateListing(updated)
        }
    }

    private val _fileStatusMessage = MutableStateFlow<String?>(null)
    val fileStatusMessage: StateFlow<String?> = _fileStatusMessage.asStateFlow()

    fun clearFileStatusMessage() {
        _fileStatusMessage.value = null
    }

    fun exportListingsToUri(storage: ListingsFileStorage, uri: Uri) {
        viewModelScope.launch {
            val currentItems = allListings.value.map { listing ->
                ExportedListing(
                    id = listing.id.toInt(),
                    title = listing.title,
                    category = listing.category,
                    platform = listing.platform,
                    price = listing.price,
                    sellerName = listing.sellerName,
                    description = listing.description,
                    isSold = listing.isSold
                )
            }

            storage.writeListingsJson(uri, currentItems)
                .onSuccess { count ->
                    _fileStatusMessage.value = "Exported $count listings to JSON"
                }
                .onFailure { error ->
                    _fileStatusMessage.value =
                        "Export failed: ${error.localizedMessage ?: "Unknown error"}"
                }
        }
    }

    fun importListingsFromUri(storage: ListingsFileStorage, uri: Uri) {
        viewModelScope.launch {
            storage.readListingsJson(uri)
                .onSuccess { importedItems ->
                    val currentName = userProfile.value.displayName.ifBlank { currentUserName }
                    val existingItems = allListings.value
                    var addedCount = 0

                    withContext(Dispatchers.IO) {
                        importedItems.forEach { item ->
                            val seller = item.sellerName.ifBlank { currentName }
                            val alreadyExists = existingItems.any { existing ->
                                existing.title.equals(item.title, ignoreCase = true) &&
                                        existing.sellerName.equals(seller, ignoreCase = true) &&
                                        existing.price == item.price
                            }
                            if (!alreadyExists) {
                                val isOwner = seller.equals(currentName, ignoreCase = true) ||
                                        seller.equals("Alex River", ignoreCase = true) ||
                                        seller.equals("Alex_Gamer", ignoreCase = true)
                                repository.insertListing(
                                    ListingEntity(
                                        title = item.title,
                                        category = item.category,
                                        price = item.price,
                                        sellerName = seller,
                                        description = item.description,
                                        platform = item.platform,
                                        isUserListing = isOwner,
                                        isSold = item.isSold
                                    )
                                )
                                addedCount++
                            }
                        }
                    }
                    _fileStatusMessage.value =
                        "Imported $addedCount new listing(s) (${importedItems.size} in file)"
                }
                .onFailure { error ->
                    _fileStatusMessage.value =
                        "Import failed: ${error.localizedMessage ?: "Invalid JSON"}"
                }
        }
    }

    fun deleteListing(listing: ListingEntity) {
        viewModelScope.launch {
            repository.deleteListing(listing)
        }
    }

    // Checkout & Escrow flows

    /**
     * Moves the cart total from the available balance into the frozen escrow balance (Room),
     * records a FREEZE transaction, creates the orders and marks listings as sold.
     *
     * [onComplete] is always invoked on the main thread.
     */
    fun checkoutCartItems(cartItems: List<DigitalProduct>, onComplete: (Boolean, String) -> Unit) {
        if (cartItems.isEmpty()) {
            onComplete(false, "Your cart is empty")
            return
        }

        val totalAmount = cartItems.sumOf { it.price }

        viewModelScope.launch(Dispatchers.IO) {
            val frozen = walletRepository.freezeEscrow(
                amount = totalAmount,
                title = "Escrow hold · ${cartItems.size} item(s) · ${totalAmount.asCurrency()}"
            )

            if (!frozen) {
                val available = walletRepository.wallet().availableBalance
                val message = "Insufficient balance: ${totalAmount.asCurrency()} needed, " +
                        "${available.asCurrency()} available."
                withContext(Dispatchers.Main) { onComplete(false, message) }
                return@launch
            }

            val newOrders = cartItems.map { item ->
                val listingId = if (item.id.startsWith("lot_")) {
                    item.id.removePrefix("lot_").toLongOrNull() ?: 0L
                } else 0L

                val seller = if (listingId > 0L) {
                    allListings.value.find { it.id == listingId }?.sellerName ?: "MarketplaceSeller"
                } else {
                    "NanaDrop Direct"
                }

                val buyer = userProfile.value.displayName.ifBlank { currentUserName }

                OrderEntity(
                    listingId = listingId,
                    title = item.title,
                    category = item.category,
                    platform = item.platform,
                    price = item.price,
                    buyerName = buyer,
                    sellerName = seller,
                    status = OrderEntity.STATUS_ESCROW,
                    createdAt = System.currentTimeMillis(),
                    deliveryInfo = "Digital Key / Item access code pending seller delivery."
                )
            }

            repository.insertOrders(newOrders)

            // Mark marketplace listings as sold so they leave the storefront.
            cartItems.forEach { item ->
                if (item.id.startsWith("lot_")) {
                    val listingId = item.id.removePrefix("lot_").toLongOrNull()
                    val listing = listingId?.let { id -> allListings.value.find { it.id == id } }
                    if (listing != null) {
                        repository.updateListing(listing.copy(isSold = true))
                    }
                }
            }

            val message = "${totalAmount.asCurrency()} held in escrow for " +
                    "${newOrders.size} order(s)."
            withContext(Dispatchers.Main) { onComplete(true, message) }
        }
    }

    /**
     * Applies an escrow status change and settles the money in the Room wallet.
     *
     * - [OrderEntity.STATUS_COMPLETED]: the escrow is released; it is credited to the
     *   available balance + total earned when the current user is the seller.
     * - [OrderEntity.STATUS_CANCELLED]: the frozen hold is refunded to the buyer.
     */
    fun updateOrderStatus(order: OrderEntity, newStatus: String, deliveryCode: String = "") {
        viewModelScope.launch(Dispatchers.IO) {
            val updatedDelivery =
                if (deliveryCode.isNotBlank()) deliveryCode else order.deliveryInfo

            if (order.status != OrderEntity.STATUS_COMPLETED && newStatus == OrderEntity.STATUS_COMPLETED) {
                userPreferencesRepository.incrementCompletedDeals()
            }

            val currentName = userProfile.value.displayName
            val isUserSeller =
                order.sellerName == currentName || order.sellerName == currentUserName || order.sellerName == "Alex_Gamer"
            val isUserBuyer =
                order.buyerName == currentName || order.buyerName == currentUserName || order.buyerName == "User"

            when (newStatus) {
                OrderEntity.STATUS_COMPLETED -> if (isUserSeller) {
                    walletRepository.creditEscrowEarning(
                        amount = order.price,
                        title = "Escrow payout · ${order.title}"
                    )
                } else {
                    walletRepository.releaseEscrow(
                        amount = order.price,
                        title = "Escrow released · ${order.title}"
                    )
                }

                OrderEntity.STATUS_CANCELLED -> if (isUserBuyer) {
                    walletRepository.refundEscrow(
                        amount = order.price,
                        title = "Escrow refund · ${order.title}"
                    )
                }
            }

            repository.updateOrder(order.copy(status = newStatus, deliveryInfo = updatedDelivery))
        }
    }
}
