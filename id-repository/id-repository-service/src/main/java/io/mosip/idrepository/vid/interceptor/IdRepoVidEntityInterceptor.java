package io.mosip.idrepository.vid.interceptor;

import static io.mosip.idrepository.core.constant.IdRepoConstants.SPLITTER;
import static io.mosip.idrepository.core.constant.IdRepoConstants.UIN_REFID;
import static io.mosip.idrepository.core.constant.IdRepoErrorConstants.ENCRYPTION_DECRYPTION_FAILED;

import java.util.Arrays;
import java.util.List;

import org.hibernate.Interceptor;
import org.hibernate.type.Type;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import io.mosip.idrepository.core.exception.IdRepoAppException;
import io.mosip.idrepository.core.exception.IdRepoAppUncheckedException;
import io.mosip.idrepository.core.logger.IdRepoLogger;
import io.mosip.idrepository.core.security.IdRepoSecurityManager;
import io.mosip.idrepository.vid.entity.Vid;
import io.mosip.kernel.core.logger.spi.Logger;
import io.mosip.kernel.core.util.CryptoUtil;

/**
 * Hibernate interceptor encrypting {@link io.mosip.idrepository.vid.entity.Vid#uin} before flush to {@code idmap}.
 *
 * @author Manoj SP
 */
@Component
public class IdRepoVidEntityInterceptor implements Interceptor {
	
		/** Uin ref id. */
@Value("${" + UIN_REFID + "}")
	private String uinRefId;

	/** The Constant ID_REPO_ENTITY_INTERCEPTOR. */
	private static final String ID_REPO_ENTITY_INTERCEPTOR = "IdRepoEntityInterceptor";

	private transient Logger mosipLogger = IdRepoLogger.getLogger(IdRepoVidEntityInterceptor.class);

	/** The IdRepo Security Manager */
	@Lazy
	@Autowired
	private transient IdRepoSecurityManager securityManager;

	/*
	 * (non-Javadoc)
	 * 
	 * @see org.hibernate.EmptyInterceptor#onSave(java.lang.Object,
	 * java.io.Serializable, java.lang.Object[], java.lang.String[],
	 * org.hibernate.type.Type[])
	 */
	@Override
	/**
	 * On save.
	 * @param entity entity
	 * @param id id
	 * @param state state
	 * @param propertyNames property names
	 * @param types types
	 * @return boolean
	 */
	public boolean onSave(Object entity, Object id, Object[] state, String[] propertyNames, Type[] types) {
		try {
			if (entity instanceof Vid) {
				Vid vidEntity = (Vid) entity;
				if (!vidEntity.isUinEncrypted()) {
					List<String> propertyNamesList = Arrays.asList(propertyNames);
					int uinIndex = propertyNamesList.indexOf("uin");
					List<String> uinList = Arrays.asList(vidEntity.getUin().split(SPLITTER));
					byte[] encryptedUinByteWithSalt = securityManager.encryptWithSalt(uinList.get(1).getBytes(),
							CryptoUtil.decodePlainBase64(uinList.get(2)), uinRefId);
					String encryptedUinWithSalt = uinList.get(0) + SPLITTER + new String(encryptedUinByteWithSalt);
					vidEntity.setUin(encryptedUinWithSalt);
					vidEntity.setUinEncrypted(true);
					state[uinIndex] = vidEntity.getUin();
				}
				entity = vidEntity;
			}
		} catch (IdRepoAppException e) {
			mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_ENTITY_INTERCEPTOR, "onSave", "\n" + e.getMessage());
			throw new IdRepoAppUncheckedException(ENCRYPTION_DECRYPTION_FAILED, e);
		}
		return Interceptor.super.onSave(entity, id, state, propertyNames, types);
	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see org.hibernate.EmptyInterceptor#onFlushDirty(java.lang.Object,
	 * java.io.Serializable, java.lang.Object[], java.lang.Object[],
	 * java.lang.String[], org.hibernate.type.Type[])
	 */
	@Override
	/**
	 * On flush dirty.
	 * @param entity entity
	 * @param id id
	 * @param currentState current state
	 * @param previousState previous state
	 * @param propertyNames property names
	 * @param types types
	 * @return boolean
	 */
	public boolean onFlushDirty(Object entity, Object id, Object[] currentState, Object[] previousState,
			String[] propertyNames, Type[] types) {
		try {
			if (entity instanceof Vid) {
				Vid vidEntity = (Vid) entity;
				if (!vidEntity.isUinEncrypted()) {
					List<String> propertyNamesList = Arrays.asList(propertyNames);
					int uinIndex = propertyNamesList.indexOf("uin");
					List<String> uinList = Arrays.asList(vidEntity.getUin().split(SPLITTER));
					byte[] encryptedUinByteWithSalt = securityManager.encryptWithSalt(uinList.get(1).getBytes(),
							CryptoUtil.decodePlainBase64(uinList.get(2)), uinRefId);
					String encryptedUinWithSalt = uinList.get(0) + SPLITTER + new String(encryptedUinByteWithSalt);
					vidEntity.setUin(encryptedUinWithSalt);
					vidEntity.setUinEncrypted(true);
					currentState[uinIndex] = vidEntity.getUin();
				}
				entity = vidEntity;
			}
		} catch (IdRepoAppException e) {
			mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_ENTITY_INTERCEPTOR, "onFlushDirty", "\n" + e.getMessage());
			throw new IdRepoAppUncheckedException(ENCRYPTION_DECRYPTION_FAILED, e);
		}
		return Interceptor.super.onFlushDirty(entity, id, currentState, currentState, propertyNames, types);
	}
}