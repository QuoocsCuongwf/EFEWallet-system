package com.QuoocsCuongwf.EFEWallet.WalletService.service;

import com.QuoocsCuongwf.EFEWallet.AuthService.grpc.VerifyTokenRequest;
import com.QuoocsCuongwf.EFEWallet.AuthService.grpc.VerifyTokenResponse;
import com.QuoocsCuongwf.EFEWallet.WalletService.Enum.WalletStatus;
import com.QuoocsCuongwf.EFEWallet.WalletService.Repository.TransactionRepository;
import com.QuoocsCuongwf.EFEWallet.WalletService.Repository.WalletRepository;
import com.QuoocsCuongwf.EFEWallet.WalletService.entity.TransactionEntity;
import com.QuoocsCuongwf.EFEWallet.WalletService.entity.WalletEntity;
import com.QuoocsCuongwf.EFEWallet.WalletService.enums.TransactionStatus;
import com.QuoocsCuongwf.EFEWallet.WalletService.exception.InsufficientBalanceException;
import com.QuoocsCuongwf.EFEWallet.WalletService.grpc.WalletGrpcClient;
import com.QuoocsCuongwf.EFEWallet.WalletService.payload.KafkaMessage.TransferMessage;
import com.QuoocsCuongwf.EFEWallet.WalletService.payload.request.TransferRequest;
import com.QuoocsCuongwf.EFEWallet.WalletService.payload.response.TransferResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransactionServiceTest {
    private WalletService walletService;
    private TransactionRepository transactionRepository;
    private WalletRepository walletRepository;
    private KafkaTemplate<String, Object> kafkaTemplate;
    private WalletGrpcClient grpcClient;
    private TransactionService transactionService;

    private UUID fromUserId;
    private UUID toUserId;
    private WalletEntity fromWallet;
    private WalletEntity toWallet;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        walletService = mock(WalletService.class);
        transactionRepository = mock(TransactionRepository.class);
        walletRepository = mock(WalletRepository.class);
        kafkaTemplate = mock(KafkaTemplate.class);
        grpcClient = mock(WalletGrpcClient.class);

        transactionService = new TransactionService(
                walletService,
                transactionRepository,
                walletRepository,
                kafkaTemplate,
                grpcClient
        );
        ReflectionTestUtils.setField(transactionService, "internalSecretKey", "test-secret-key");

        fromUserId = UUID.randomUUID();
        toUserId = UUID.randomUUID();

        fromWallet = WalletEntity.builder()
                .id(UUID.randomUUID())
                .userId(fromUserId)
                .walletAddress("0xFROM_WALLET")
                .balance(new BigDecimal("100"))
                .walletStatus(WalletStatus.ACTIVATE)
                .build();

        toWallet = WalletEntity.builder()
                .id(UUID.randomUUID())
                .userId(toUserId)
                .walletAddress("0xTO_WALLET")
                .balance(new BigDecimal("50"))
                .walletStatus(WalletStatus.ACTIVATE)
                .build();

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(fromUserId.toString(), null, List.of())
        );

        when(grpcClient.verifyToken(any(VerifyTokenRequest.class)))
                .thenReturn(VerifyTokenResponse.newBuilder().setIsValid(true).build());
        when(walletRepository.findByWalletAddressForUpdate("0xTO_WALLET", WalletStatus.ACTIVATE))
                .thenReturn(Optional.of(toWallet));
        when(walletRepository.findByUserIdForUpdate(fromUserId, WalletStatus.ACTIVATE))
                .thenReturn(Optional.of(fromWallet));
        when(transactionRepository.save(any(TransactionEntity.class))).thenAnswer(invocation -> {
            TransactionEntity tx = invocation.getArgument(0);
            if (tx.getId() == null) {
                tx.setId(UUID.randomUUID());
            }
            return tx;
        });
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldThrowInsufficientBalanceAndSkipCreditAndKafkaWhenDebitReturnsFalse() {
        TransferRequest request = new TransferRequest();
        request.setToWalletAddress("0xTO_WALLET");
        request.setAmount(new BigDecimal("500"));
        request.setDescription("overdraft");

        when(walletService.debit(new BigDecimal("500"), fromUserId)).thenReturn(false);

        assertThrows(
                InsufficientBalanceException.class,
                () -> transactionService.transfer(request, "idem-fail-1")
        );

        verify(walletService, never()).credit(any(), anyString());
        verify(kafkaTemplate, never()).send(anyString(), any());
    }

    @Test
    void shouldSendKafkaMessageWithCorrectReceiverWalletOnSuccessfulTransfer() {
        TransferRequest request = new TransferRequest();
        request.setToWalletAddress("0xTO_WALLET");
        request.setAmount(new BigDecimal("25"));
        request.setDescription("payment");

        when(walletService.debit(new BigDecimal("25"), fromUserId)).thenReturn(true);
        when(walletService.credit(new BigDecimal("25"), "0xTO_WALLET")).thenReturn(true);

        TransferResponse response = transactionService.transfer(request, "idem-ok-1");

        assertEquals(TransactionStatus.SUCCESS, response.getStatus());

        ArgumentCaptor<TransferMessage> messageCaptor = ArgumentCaptor.forClass(TransferMessage.class);
        verify(kafkaTemplate).send(eq("wallet-transactions"), messageCaptor.capture());

        TransferMessage sentMessage = messageCaptor.getValue();
        assertEquals("0xFROM_WALLET", sentMessage.getWalletSend());
        assertEquals("0xTO_WALLET", sentMessage.getWalletRecive());
    }
}
