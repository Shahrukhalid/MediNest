package com.medinest.professional.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.medinest.professional.core.database.entity.InvoiceEntity
import com.medinest.professional.core.database.entity.InvoiceItemEntity
import com.medinest.professional.core.database.entity.InvoicePaymentEntity
import com.medinest.professional.core.database.entity.PatientInsuranceEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BillingDao {
    @Query("SELECT * FROM patient_insurance WHERE patient_id = :patientId AND active = 1 ORDER BY is_primary DESC, created_at DESC")
    fun observeInsurance(patientId: String): Flow<List<PatientInsuranceEntity>>

    @Query("SELECT * FROM patient_insurance WHERE id = :id")
    suspend fun getInsurance(id: String): PatientInsuranceEntity?

    @Query("UPDATE patient_insurance SET is_primary = 0 WHERE patient_id = :patientId")
    suspend fun clearPrimaryInsurance(patientId: String)

    @Insert
    suspend fun insertInsurance(e: PatientInsuranceEntity)

    @Update
    suspend fun updateInsurance(e: PatientInsuranceEntity)

    @Query("SELECT * FROM invoices WHERE patient_id = :patientId ORDER BY issued_at DESC LIMIT 200")
    fun observeInvoices(patientId: String): Flow<List<InvoiceEntity>>

    @Query("SELECT * FROM invoice_items WHERE invoice_id IN (SELECT id FROM invoices WHERE patient_id = :patientId) ORDER BY sort_order")
    fun observeItemsForPatient(patientId: String): Flow<List<InvoiceItemEntity>>

    @Query("SELECT * FROM invoice_payments WHERE invoice_id IN (SELECT id FROM invoices WHERE patient_id = :patientId) ORDER BY received_at")
    fun observePaymentsForPatient(patientId: String): Flow<List<InvoicePaymentEntity>>

    @Query("SELECT * FROM invoices WHERE id = :id")
    suspend fun getInvoice(id: String): InvoiceEntity?

    @Query("SELECT COALESCE(MAX(invoice_number), 0) FROM invoices WHERE clinic_id = :clinicId")
    suspend fun maxInvoiceNumber(clinicId: String): Long

    @Insert
    suspend fun insertInvoice(e: InvoiceEntity)

    @Update
    suspend fun updateInvoice(e: InvoiceEntity)

    @Insert
    suspend fun insertItems(items: List<InvoiceItemEntity>)

    @Insert
    suspend fun insertPayment(p: InvoicePaymentEntity)
}
